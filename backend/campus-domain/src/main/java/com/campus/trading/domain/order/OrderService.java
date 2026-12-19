package com.campus.trading.domain.order;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.lock.RedisLuaDistributedLock;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.event.OutboxEventEntity;
import com.campus.trading.domain.event.OutboxEventMapper;
import com.campus.trading.domain.event.OutboxEventStatus;
import com.campus.trading.domain.event.OutboxEventType;
import com.campus.trading.domain.item.ItemCacheEvictor;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemImageEntity;
import com.campus.trading.domain.item.ItemImageMapper;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.reference.PickupPointEntity;
import com.campus.trading.domain.reference.PickupPointMapper;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class OrderService {

    public static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final DateTimeFormatter ORDER_NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String ITEM_LOCK_PREFIX = "lock:item:";
    private static final int LOCK_MAX_ATTEMPTS = 3;

    private final SecureRandom secureRandom = new SecureRandom();
    private final OrderMapper orderMapper;
    private final ItemMapper itemMapper;
    private final ItemImageMapper itemImageMapper;
    private final UserMapper userMapper;
    private final PickupPointMapper pickupPointMapper;
    private final OutboxEventMapper outboxEventMapper;
    private final RedisLuaDistributedLock distributedLock;
    private final ItemCacheEvictor itemCacheEvictor;
    private final NotificationService notificationService;
    private final StorageService storageService;
    private final DfaSensitiveWordFilter sensitiveWordFilter;
    private final OrderProperties orderProperties;
    private final TransactionTemplate transactionTemplate;

    public OrderService(
            OrderMapper orderMapper,
            ItemMapper itemMapper,
            ItemImageMapper itemImageMapper,
            UserMapper userMapper,
            PickupPointMapper pickupPointMapper,
            OutboxEventMapper outboxEventMapper,
            RedisLuaDistributedLock distributedLock,
            ItemCacheEvictor itemCacheEvictor,
            NotificationService notificationService,
            StorageService storageService,
            DfaSensitiveWordFilter sensitiveWordFilter,
            OrderProperties orderProperties,
            TransactionTemplate transactionTemplate
    ) {
        this.orderMapper = orderMapper;
        this.itemMapper = itemMapper;
        this.itemImageMapper = itemImageMapper;
        this.userMapper = userMapper;
        this.pickupPointMapper = pickupPointMapper;
        this.outboxEventMapper = outboxEventMapper;
        this.distributedLock = distributedLock;
        this.itemCacheEvictor = itemCacheEvictor;
        this.notificationService = notificationService;
        this.storageService = storageService;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.orderProperties = orderProperties;
        this.transactionTemplate = transactionTemplate;
    }

    public OrderDetailData placeOrder(Long buyerId, PlaceOrderCommand command) {
        if (buyerId == null || command == null || command.itemId() == null || command.itemId() <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "无效的商品编号");
        }
        if (command.quantity() < 1 || command.quantity() > 99) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "购买数量须在 1 至 99 件之间");
        }
        String sanitizedNote = sanitizeOptionalText(command.meetupTimeNote(), 120, "面交时间备注");
        String sanitizedPickupLocation = sanitizeOptionalText(command.pickupLocation(), 100, "面交地点");

        String lockKey = ITEM_LOCK_PREFIX + command.itemId();
        String lockToken = acquireItemLock(lockKey, command.itemId());
        OrderEntity created;
        try {
            created = transactionTemplate.execute(status -> {
                ItemEntity item = itemMapper.selectById(command.itemId());
                if (item == null || item.getStatus() == ItemStatus.REMOVED) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
                }
                if (buyerId.equals(item.getSellerId())) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "不能预订自己发布的商品");
                }
                if (item.getStatus() != ItemStatus.ON_SALE || item.getStock() == null || item.getStock() < command.quantity()) {
                    throw new BusinessException(ErrorCode.ITEM_OUT_OF_STOCK, "商品库存不足或已下架");
                }

                Long targetPickupId = null;
                String resolvedPickupLocation = null;
                if (command.pickupLocation() != null) {
                    resolvedPickupLocation = sanitizedPickupLocation;
                } else if (command.pickupPointId() != null) {
                    PickupPointEntity point = validateOptionalPickupPoint(command.pickupPointId());
                    targetPickupId = command.pickupPointId();
                    resolvedPickupLocation = point != null ? point.getName() : null;
                } else if (item.getPickupLocation() != null && !item.getPickupLocation().isBlank()) {
                    resolvedPickupLocation = item.getPickupLocation().trim();
                } else if (item.getPickupPointId() != null) {
                    targetPickupId = item.getPickupPointId();
                    PickupPointEntity point = pickupPointMapper.selectById(targetPickupId);
                    resolvedPickupLocation = point != null ? point.getName() : null;
                }

                int updated = itemMapper.deductStockForOrder(item.getId(), command.quantity(), item.getVersion());
                if (updated != 1) {
                    throw new BusinessException(ErrorCode.ITEM_OUT_OF_STOCK, "商品库存不足或已被他人抢先预订");
                }

                LocalDateTime now = LocalDateTime.now(APP_ZONE);
                LocalDateTime confirmExpireAt = now.plus(orderProperties.getConfirmTimeout());
                BigDecimal unitPrice = item.getPrice();
                BigDecimal totalPrice = unitPrice.multiply(BigDecimal.valueOf(command.quantity()));

                OrderEntity order = new OrderEntity();
                order.setOrderNo(generateOrderNo());
                order.setItemId(item.getId());
                order.setBuyerId(buyerId);
                order.setSellerId(item.getSellerId());
                order.setQuantity(command.quantity());
                order.setUnitPrice(unitPrice);
                order.setTotalPrice(totalPrice);
                order.setStatus(OrderStatus.PENDING_CONFIRM.name());
                order.setPickupPointId(targetPickupId);
                order.setPickupLocation(resolvedPickupLocation);
                order.setMeetupTimeNote(sanitizedNote);
                order.setConfirmExpireAt(confirmExpireAt);
                order.setVersion(0);
                order.setCreatedAt(now);
                orderMapper.insert(order);

                insertOutboxEvent(OutboxEventType.ORDER_CONFIRM_TIMEOUT, order.getId(), OrderStatus.PENDING_CONFIRM, confirmExpireAt);
                notifyAfterCommitSafely(
                        item.getSellerId(),
                        NotificationType.ORDER_CREATED,
                        "您有新的商品预订订单",
                        "有同学预订了您的「" + item.getTitle() + "」（" + command.quantity() + "件），请在规定时间内确认接单。",
                        "ORDER",
                        order.getId()
                );
                itemCacheEvictor.evictItemAfterCommit(item.getId());
                return order;
            });
        } finally {
            releaseItemLock(lockKey, lockToken);
        }
        return toDetailData(created);
    }

    public OrderDetailData confirmOrder(Long sellerId, Long orderId, Long pickupPointId, String meetupTimeNote) {
        return confirmOrder(sellerId, orderId, pickupPointId, null, meetupTimeNote);
    }

    public OrderDetailData confirmOrder(
            Long sellerId,
            Long orderId,
            Long pickupPointId,
            String pickupLocation,
            String meetupTimeNote
    ) {
        String sanitizedNote = sanitizeOptionalText(meetupTimeNote, 120, "面交时间备注");
        String sanitizedPickupLocation = sanitizeOptionalText(pickupLocation, 100, "面交地点");
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            if (!sellerId.equals(order.getSellerId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅卖家可确认接单");
            }
            if (!OrderStatus.PENDING_CONFIRM.name().equals(order.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "当前订单状态不可接单");
            }
            LocalDateTime now = LocalDateTime.now(APP_ZONE);
            if (order.getConfirmExpireAt() != null && !order.getConfirmExpireAt().isAfter(now)) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单接单已超时，无法确认");
            }

            Long resolvedPickupId;
            String resolvedPickupLocation;
            if (pickupLocation != null) {
                resolvedPickupId = null;
                resolvedPickupLocation = sanitizedPickupLocation;
            } else if (pickupPointId != null) {
                PickupPointEntity point = validateOptionalPickupPoint(pickupPointId);
                resolvedPickupId = pickupPointId;
                resolvedPickupLocation = point != null ? point.getName() : null;
            } else {
                resolvedPickupId = order.getPickupPointId();
                resolvedPickupLocation = order.getPickupLocation();
            }

            String resolvedNote = sanitizedNote != null ? sanitizedNote : order.getMeetupTimeNote();
            LocalDateTime meetupExpireAt = now.plus(orderProperties.getMeetupTimeout());

            int updated = orderMapper.confirmOrder(
                    orderId,
                    sellerId,
                    resolvedPickupId,
                    resolvedPickupLocation,
                    resolvedNote,
                    meetupExpireAt,
                    order.getVersion()
            );
            if (updated != 1) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
            }
            insertOutboxEvent(OutboxEventType.ORDER_MEETUP_TIMEOUT, orderId, OrderStatus.MEETUP_PENDING, meetupExpireAt);
            notifyAfterCommitSafely(
                    order.getBuyerId(),
                    NotificationType.ORDER_CONFIRMED,
                    "卖家已确认接单",
                    "订单 " + order.getOrderNo() + " 卖家已接单，请按约定时间前往约定地点当面验货交款。",
                    "ORDER",
                    orderId
            );
        });
        return getOrderDetail(sellerId, orderId);
    }

    public OrderDetailData cancelPendingByBuyer(Long buyerId, Long orderId, String reason) {
        String sanitizedReason = sanitizeOptionalText(reason, 255, "取消原因");
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            if (!buyerId.equals(order.getBuyerId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅买家可取消该预订");
            }
            cancelPendingInternal(order, sanitizedReason != null ? sanitizedReason : "买家主动取消");
            notifyAfterCommitSafely(
                    order.getSellerId(),
                    NotificationType.ORDER_CANCELLED,
                    "买家已取消预订订单",
                    "订单 " + order.getOrderNo() + " 已被买家取消，商品库存已自动回补。",
                    "ORDER",
                    orderId
            );
        });
        return getOrderDetail(buyerId, orderId);
    }

    public OrderDetailData rejectPendingBySeller(Long sellerId, Long orderId, String reason) {
        String sanitizedReason = sanitizeOptionalText(reason, 255, "拒绝原因");
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            if (!sellerId.equals(order.getSellerId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅卖家可拒绝接单");
            }
            cancelPendingInternal(order, sanitizedReason != null ? sanitizedReason : "卖家拒绝接单");
            notifyAfterCommitSafely(
                    order.getBuyerId(),
                    NotificationType.ORDER_CANCELLED,
                    "卖家已拒绝接单",
                    "订单 " + order.getOrderNo() + " 已被卖家拒绝接单。",
                    "ORDER",
                    orderId
            );
        });
        return getOrderDetail(sellerId, orderId);
    }

    public OrderDetailData completeOrder(Long actorId, Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            if (actorId == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作该订单");
            }
            boolean isBuyer = actorId.equals(order.getBuyerId());
            boolean isSeller = actorId.equals(order.getSellerId());
            if (!isBuyer && !isSeller) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作该订单");
            }
            if (!OrderStatus.MEETUP_PENDING.name().equals(order.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "仅待面交状态订单可确认完成");
            }
            int updated = orderMapper.completeMeetupOrder(orderId, LocalDateTime.now(APP_ZONE), order.getVersion());
            if (updated != 1) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
            }
            int stockUpdated = itemMapper.consumeLockedStockOnComplete(order.getItemId(), order.getQuantity());
            requireItemStockMutation(stockUpdated, orderId, order.getItemId(), order.getQuantity(), "consumeLockedStockOnComplete");
            Long counterpartyId = isBuyer ? order.getSellerId() : order.getBuyerId();
            notifyAfterCommitSafely(
                    counterpartyId,
                    NotificationType.ORDER_COMPLETED,
                    "面交订单已完成",
                    "订单 " + order.getOrderNo() + " 已确认完成，现在可以互相评价并累积信用分。",
                    "ORDER",
                    orderId
            );
            itemCacheEvictor.evictItemAfterCommit(order.getItemId());
        });
        return getOrderDetail(actorId, orderId);
    }

    public OrderDetailData requestMeetupCancel(Long actorId, Long orderId, String reason) {
        String sanitizedReason = sanitizeOptionalText(reason, 255, "取消原因");
        if (sanitizedReason == null || sanitizedReason.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写协商取消原因");
        }
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            requireParticipant(actorId, order);
            if (!OrderStatus.MEETUP_PENDING.name().equals(order.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "仅待面交状态可发起协商取消");
            }
            if (order.getCancelRequestedBy() != null) {
                throw new BusinessException(ErrorCode.CONFLICT, "当前已有进行中的取消申请");
            }
            int updated = orderMapper.requestMeetupCancel(orderId, actorId, sanitizedReason, LocalDateTime.now(APP_ZONE), order.getVersion());
            if (updated != 1) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
            }
            Long counterpartyId = actorId.equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
            notifyAfterCommitSafely(
                    counterpartyId,
                    NotificationType.ORDER_CANCEL_REQUESTED,
                    "对方发起了协商取消申请",
                    "订单 " + order.getOrderNo() + " 有新的协商取消申请（原因：" + sanitizedReason + "），请及时处理。",
                    "ORDER",
                    orderId
            );
        });
        return getOrderDetail(actorId, orderId);
    }

    public OrderDetailData approveMeetupCancel(Long actorId, Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            requireParticipant(actorId, order);
            if (!OrderStatus.MEETUP_PENDING.name().equals(order.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "当前订单状态不可同意取消");
            }
            if (order.getCancelRequestedBy() == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "当前没有待处理的取消申请");
            }
            if (actorId.equals(order.getCancelRequestedBy())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "需等待交易对方同意取消申请");
            }
            int updated = orderMapper.approveMeetupCancel(orderId, actorId, LocalDateTime.now(APP_ZONE), order.getVersion());
            if (updated != 1) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
            }
            int stockUpdated = itemMapper.releaseLockedStock(order.getItemId(), order.getQuantity());
            requireItemStockMutation(stockUpdated, orderId, order.getItemId(), order.getQuantity(), "approveMeetupCancel");
            notifyAfterCommitSafely(
                    order.getCancelRequestedBy(),
                    NotificationType.ORDER_CANCELLED,
                    "对方已同意协商取消",
                    "订单 " + order.getOrderNo() + " 已协商取消，商品库存已回补。",
                    "ORDER",
                    orderId
            );
            itemCacheEvictor.evictItemAfterCommit(order.getItemId());
        });
        return getOrderDetail(actorId, orderId);
    }

    public OrderDetailData rejectMeetupCancel(Long actorId, Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = requireOrder(orderId);
            requireParticipant(actorId, order);
            if (!OrderStatus.MEETUP_PENDING.name().equals(order.getStatus())) {
                throw new BusinessException(ErrorCode.CONFLICT, "当前订单状态不可拒绝取消申请");
            }
            if (order.getCancelRequestedBy() == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "当前没有待处理的取消申请");
            }
            if (actorId.equals(order.getCancelRequestedBy())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "不能拒绝自己发起的取消申请");
            }
            int updated = orderMapper.rejectMeetupCancel(orderId, actorId, order.getVersion());
            if (updated != 1) {
                throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
            }
            notifyAfterCommitSafely(
                    order.getCancelRequestedBy(),
                    NotificationType.SYSTEM,
                    "协商取消申请已被拒绝",
                    "对方拒绝了订单 " + order.getOrderNo() + " 的取消申请，订单保持待面交状态。",
                    "ORDER",
                    orderId
            );
        });
        return getOrderDetail(actorId, orderId);
    }

    public boolean cancelExpiredOrder(Long orderId, OrderStatus expectedStatus) {
        if (orderId == null || expectedStatus == null) {
            return false;
        }
        Boolean cancelled = transactionTemplate.execute(status -> {
            OrderEntity order = orderMapper.selectById(orderId);
            if (order == null || !expectedStatus.name().equals(order.getStatus())) {
                return false;
            }
            LocalDateTime now = LocalDateTime.now(APP_ZONE);
            if (expectedStatus == OrderStatus.PENDING_CONFIRM) {
                int updated = orderMapper.cancelExpiredPendingOrder(orderId, "卖家超时未接单，系统自动关闭", now);
                if (updated == 1) {
                    int stockUpdated = itemMapper.releaseLockedStock(order.getItemId(), order.getQuantity());
                    requireItemStockMutation(stockUpdated, orderId, order.getItemId(), order.getQuantity(), "cancelExpiredPendingOrder");
                    userMapper.adjustCreditScore(order.getSellerId(), -1);
                    notifyAfterCommitSafely(
                            order.getBuyerId(),
                            NotificationType.ORDER_CANCELLED,
                            "订单因卖家超时未接单已关闭",
                            "订单 " + order.getOrderNo() + " 超过接单时限已自动关闭，商品已释放。",
                            "ORDER",
                            orderId
                    );
                    notifyAfterCommitSafely(
                            order.getSellerId(),
                            NotificationType.ORDER_CANCELLED,
                            "订单超时未接单已自动关闭（信用分 -1）",
                            "订单 " + order.getOrderNo() + " 超时未响应已自动关闭并扣除 1 分信用，库存已恢复。",
                            "ORDER",
                            orderId
                    );
                    itemCacheEvictor.evictItemAfterCommit(order.getItemId());
                    return true;
                }
                return false;
            }
            if (expectedStatus == OrderStatus.MEETUP_PENDING) {
                int updated = orderMapper.cancelExpiredMeetupOrder(orderId, "超过7天面交保护期，系统自动关闭", now);
                if (updated == 1) {
                    int stockUpdated = itemMapper.releaseLockedStock(order.getItemId(), order.getQuantity());
                    requireItemStockMutation(stockUpdated, orderId, order.getItemId(), order.getQuantity(), "cancelExpiredMeetupOrder");
                    notifyAfterCommitSafely(
                            order.getBuyerId(),
                            NotificationType.ORDER_CANCELLED,
                            "订单超过7天面交保护期已关闭",
                            "订单 " + order.getOrderNo() + " 超过7天未完成面交确认，系统已自动关闭。",
                            "ORDER",
                            orderId
                    );
                    notifyAfterCommitSafely(
                            order.getSellerId(),
                            NotificationType.ORDER_CANCELLED,
                            "订单超过7天面交保护期已关闭",
                            "订单 " + order.getOrderNo() + " 超过7天未完成面交确认，系统已自动关闭并回补库存。",
                            "ORDER",
                            orderId
                    );
                    itemCacheEvictor.evictItemAfterCommit(order.getItemId());
                    return true;
                }
                return false;
            }
            return false;
        });
        return Boolean.TRUE.equals(cancelled);
    }

    public OrderDetailData getOrderDetail(Long actorId, Long orderId) {
        OrderEntity order = requireOrder(orderId);
        requireParticipant(actorId, order);
        return toDetailData(order);
    }

    public PageResult<OrderSummaryData> listOrders(Long actorId, String role, OrderStatus statusFilter, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        String normalizedRole = role != null ? role.trim().toUpperCase(Locale.ROOT) : "BUYER";
        if (!"BUYER".equals(normalizedRole) && !"SELLER".equals(normalizedRole)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "无效的订单角色筛选参数");
        }
        boolean asSeller = "SELLER".equals(normalizedRole);

        LambdaQueryWrapper<OrderEntity> wrapper = new LambdaQueryWrapper<>();
        if (asSeller) {
            wrapper.eq(OrderEntity::getSellerId, actorId);
        } else {
            wrapper.eq(OrderEntity::getBuyerId, actorId);
        }
        if (statusFilter != null) {
            wrapper.eq(OrderEntity::getStatus, statusFilter.name());
        }
        wrapper.orderByDesc(OrderEntity::getCreatedAt).orderByDesc(OrderEntity::getId);

        Page<OrderEntity> pageResult = orderMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<OrderEntity> orders = pageResult.getRecords();
        if (orders.isEmpty()) {
            return new PageResult<>(List.of(), pageResult.getTotal(), safePage, safeSize);
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        Set<Long> pickupIds = new HashSet<>();
        for (OrderEntity o : orders) {
            itemIds.add(o.getItemId());
            userIds.add(o.getBuyerId());
            userIds.add(o.getSellerId());
            if ((o.getPickupLocation() == null || o.getPickupLocation().isBlank()) && o.getPickupPointId() != null) {
                pickupIds.add(o.getPickupPointId());
            }
        }

        Map<Long, ItemEntity> itemMap = indexById(itemMapper.selectByIds(itemIds), ItemEntity::getId);
        Map<Long, UserEntity> userMap = indexById(userMapper.selectByIds(userIds), UserEntity::getId);
        Map<Long, PickupPointEntity> pickupMap = pickupIds.isEmpty()
                ? Collections.emptyMap()
                : indexById(pickupPointMapper.selectByIds(pickupIds), PickupPointEntity::getId);
        Map<Long, String> coverUrlMap = loadCoverUrls(itemIds);

        List<OrderSummaryData> summaries = orders.stream().map(o -> {
            ItemEntity item = itemMap.get(o.getItemId());
            UserEntity buyer = userMap.get(o.getBuyerId());
            UserEntity seller = userMap.get(o.getSellerId());
            PickupPointEntity pickup = o.getPickupPointId() != null ? pickupMap.get(o.getPickupPointId()) : null;
            String resolvedLocation = resolveOrderPickupLocation(o, pickup);
            return new OrderSummaryData(
                    o.getId(),
                    o.getOrderNo(),
                    o.getItemId(),
                    item != null ? item.getTitle() : "商品#" + o.getItemId(),
                    coverUrlMap.get(o.getItemId()),
                    o.getBuyerId(),
                    buyer != null ? buyer.getNickname() : "校内同学",
                    o.getSellerId(),
                    seller != null ? seller.getNickname() : "校内同学",
                    o.getQuantity(),
                    o.getUnitPrice(),
                    o.getTotalPrice(),
                    OrderStatus.valueOf(o.getStatus()),
                    o.getPickupPointId(),
                    resolvedLocation,
                    resolvedLocation != null ? resolvedLocation : "私聊约定地点",
                    o.getConfirmExpireAt(),
                    o.getMeetupExpireAt(),
                    o.getCancelRequestedBy(),
                    o.getCreatedAt()
            );
        }).toList();

        return new PageResult<>(summaries, pageResult.getTotal(), safePage, safeSize);
    }

    private void cancelPendingInternal(OrderEntity order, String reason) {
        if (!OrderStatus.PENDING_CONFIRM.name().equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "当前订单状态不可取消");
        }
        int updated = orderMapper.cancelPendingOrder(order.getId(), reason, LocalDateTime.now(APP_ZONE), order.getVersion());
        if (updated != 1) {
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
        }
        int stockUpdated = itemMapper.releaseLockedStock(order.getItemId(), order.getQuantity());
        requireItemStockMutation(stockUpdated, order.getId(), order.getItemId(), order.getQuantity(), "cancelPendingInternal");
        itemCacheEvictor.evictItemAfterCommit(order.getItemId());
    }

    private void requireItemStockMutation(int updated, Long orderId, Long itemId, int quantity, String action) {
        if (updated != 1) {
            log.error("Inventory invariant violation during {}: orderId={}, itemId={}, quantity={}, updated={}",
                    action, orderId, itemId, quantity, updated);
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "商品库存状态异常，操作已回滚");
        }
    }

    private String acquireItemLock(String lockKey, Long itemId) {
        for (int attempt = 1; attempt <= LOCK_MAX_ATTEMPTS; attempt++) {
            try {
                Optional<String> acquired = distributedLock.tryLock(lockKey, orderProperties.getLockTtl());
                if (acquired.isPresent()) {
                    return acquired.get();
                }
            } catch (RuntimeException ex) {
                log.warn("redis-state lock unavailable for item {}, failing open to MySQL CAS: {}", itemId, ex.getMessage());
                return null;
            }
            if (attempt < LOCK_MAX_ATTEMPTS) {
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextInt(35, 60));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException(ErrorCode.CONFLICT, "当前抢购人数较多，请稍后重试");
                }
            }
        }
        throw new BusinessException(ErrorCode.CONFLICT, "当前抢购人数较多，请稍后重试");
    }

    private void releaseItemLock(String lockKey, String lockToken) {
        if (lockToken == null) {
            return;
        }
        try {
            distributedLock.unlock(lockKey, lockToken);
        } catch (RuntimeException ex) {
            log.warn("Failed to release item lock {}: {}", lockKey, ex.getMessage());
        }
    }

    private void insertOutboxEvent(OutboxEventType eventType, Long orderId, OrderStatus expectedStatus, LocalDateTime executeAt) {
        OutboxEventEntity event = new OutboxEventEntity();
        event.setEventType(eventType.name());
        event.setAggregateId(String.valueOf(orderId));
        event.setPayload("{\"orderId\":" + orderId + ",\"expectedStatus\":\"" + expectedStatus.name() + "\"}");
        event.setStatus(OutboxEventStatus.PENDING.name());
        event.setExecuteAt(executeAt);
        event.setRetryCount(0);
        outboxEventMapper.insert(event);
    }

    private OrderEntity requireOrder(Long orderId) {
        if (orderId == null || orderId <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "无效的订单编号");
        }
        OrderEntity order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return order;
    }

    private void requireParticipant(Long actorId, OrderEntity order) {
        if (actorId == null || (!actorId.equals(order.getBuyerId()) && !actorId.equals(order.getSellerId()))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问该订单");
        }
    }

    private PickupPointEntity validateOptionalPickupPoint(Long pickupPointId) {
        if (pickupPointId == null) {
            return null;
        }
        if (pickupPointId <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择有效的校内自提点");
        }
        PickupPointEntity point = pickupPointMapper.selectById(pickupPointId);
        if (point == null || !Boolean.TRUE.equals(point.getEnabled())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "所选校内自提点不可用");
        }
        return point;
    }

    private String resolveOrderPickupLocation(OrderEntity order, PickupPointEntity legacyPickup) {
        if (order.getPickupLocation() != null && !order.getPickupLocation().isBlank()) {
            return order.getPickupLocation().trim();
        }
        if (legacyPickup != null && legacyPickup.getName() != null && !legacyPickup.getName().isBlank()) {
            return legacyPickup.getName();
        }
        return null;
    }

    private String sanitizeOptionalText(String raw, int maxLen, String fieldLabel) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLen) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, fieldLabel + "长度不能超过 " + maxLen + " 字");
        }
        if (sensitiveWordFilter.containsSensitiveWord(trimmed)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, fieldLabel + "包含违规敏感词，请修改后重试");
        }
        return trimmed;
    }

    private String generateOrderNo() {
        String ts = LocalDateTime.now(APP_ZONE).format(ORDER_NO_FMT);
        String suffix = String.format(Locale.ROOT, "%06X", secureRandom.nextInt(0x1000000));
        return "ORD" + ts + suffix;
    }

    private OrderDetailData toDetailData(OrderEntity o) {
        ItemEntity item = itemMapper.selectById(o.getItemId());
        UserEntity buyer = userMapper.selectById(o.getBuyerId());
        UserEntity seller = userMapper.selectById(o.getSellerId());
        PickupPointEntity pickup = ((o.getPickupLocation() == null || o.getPickupLocation().isBlank()) && o.getPickupPointId() != null)
                ? pickupPointMapper.selectById(o.getPickupPointId())
                : null;
        String resolvedLocation = resolveOrderPickupLocation(o, pickup);
        Map<Long, String> coverMap = loadCoverUrls(Set.of(o.getItemId()));
        OrderStatus status = OrderStatus.valueOf(o.getStatus());

        return new OrderDetailData(
                o.getId(),
                o.getOrderNo(),
                o.getItemId(),
                item != null ? item.getTitle() : "商品#" + o.getItemId(),
                coverMap.get(o.getItemId()),
                o.getBuyerId(),
                buyer != null ? buyer.getNickname() : "校内同学",
                buyer != null ? buyer.getCreditScore() : 100,
                o.getSellerId(),
                seller != null ? seller.getNickname() : "校内同学",
                seller != null ? seller.getCreditScore() : 100,
                o.getQuantity(),
                o.getUnitPrice(),
                o.getTotalPrice(),
                status,
                o.getPickupPointId(),
                resolvedLocation,
                resolvedLocation != null ? resolvedLocation : "私聊约定地点",
                o.getMeetupTimeNote(),
                o.getConfirmExpireAt(),
                o.getMeetupExpireAt(),
                o.getCancelRequestedBy(),
                o.getCancelReason(),
                o.getCancelRequestedAt(),
                o.getCompletedAt(),
                o.getCancelledAt(),
                o.getCreatedAt()
        );
    }

    private Map<Long, String> loadCoverUrls(Set<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<ItemImageEntity> imgs = itemImageMapper.selectList(new LambdaQueryWrapper<ItemImageEntity>()
                .in(ItemImageEntity::getItemId, itemIds)
                .orderByAsc(ItemImageEntity::getSortOrder, ItemImageEntity::getId));
        Map<Long, String> covers = new HashMap<>();
        for (ItemImageEntity img : imgs) {
            covers.putIfAbsent(img.getItemId(), storageService.buildPublicUrl(img.getObjectKey()));
        }
        return covers;
    }

    private <T> Map<Long, T> indexById(List<T> items, java.util.function.Function<T, Long> idExtractor) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, T> map = new HashMap<>(items.size());
        for (T item : items) {
            map.put(idExtractor.apply(item), item);
        }
        return map;
    }

    private void notifyAfterCommitSafely(
            Long userId,
            NotificationType type,
            String title,
            String content,
            String refType,
            Long refId
    ) {
        try {
            notificationService.notifyUserAfterCommitSafely(userId, type, title, content, refType, refId);
        } catch (Exception ex) {
            log.warn("Non-fatal notification failure for user {} type {} refId {}: {}",
                    userId, type, refId, ex.getMessage());
        }
    }
}
