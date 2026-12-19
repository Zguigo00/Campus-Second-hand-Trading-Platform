package com.campus.trading.domain.governance;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.text.TextTruncator;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.item.ItemCacheEvictor;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class AdminModerationService {

    private static final Logger log = LoggerFactory.getLogger(AdminModerationService.class);
    private static final int MAX_PAGE_SIZE = 50;

    private final UserMapper userMapper;
    private final ItemMapper itemMapper;
    private final OrderMapper orderMapper;
    private final AuthService authService;
    private final ItemCacheEvictor itemCacheEvictor;
    private final NotificationService notificationService;

    public AdminModerationService(
            UserMapper userMapper,
            ItemMapper itemMapper,
            OrderMapper orderMapper,
            AuthService authService,
            ItemCacheEvictor itemCacheEvictor,
            NotificationService notificationService
    ) {
        this.userMapper = userMapper;
        this.itemMapper = itemMapper;
        this.orderMapper = orderMapper;
        this.authService = authService;
        this.itemCacheEvictor = itemCacheEvictor;
        this.notificationService = notificationService;
    }

    public PageResult<AdminUserSummaryData> listUsers(String keyword, UserStatus status, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        LambdaQueryWrapper<UserEntity> wrapper = new LambdaQueryWrapper<UserEntity>()
                .orderByDesc(UserEntity::getCreatedAt)
                .orderByDesc(UserEntity::getId);
        if (status != null) {
            wrapper.eq(UserEntity::getStatus, status);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(UserEntity::getNickname, kw)
                    .or().like(UserEntity::getStudentNo, kw)
                    .or().like(UserEntity::getEmail, kw));
        }
        Page<UserEntity> res = userMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<AdminUserSummaryData> records = res.getRecords().stream()
                .map(u -> new AdminUserSummaryData(
                        u.getId(),
                        u.getStudentNo(),
                        u.getEmail(),
                        u.getNickname(),
                        u.getRole(),
                        u.getStatus(),
                        u.getCreditScore() != null ? u.getCreditScore() : 100,
                        u.getPositiveReviews() != null ? u.getPositiveReviews() : 0,
                        u.getTotalReviews() != null ? u.getTotalReviews() : 0,
                        u.getCreatedAt()
                ))
                .toList();
        return new PageResult<>(records, res.getTotal(), safePage, safeSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public BanCascadeResult banUser(Long adminId, Long targetUserId, String rawReason) {
        if (adminId.equals(targetUserId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "不能封禁当前管理员账号");
        }
        UserEntity target = userMapper.selectById(targetUserId);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "目标用户不存在");
        }
        if (target.getRole() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "不允许封禁管理员账号");
        }

        String reason = normalizeReason(rawReason, "账号因违规被管理员封禁");

        // 1. Mark user BANNED & invalidate tokens in MySQL + redis-state
        authService.markUserBanned(targetUserId);

        // 2. Collect & off-shelf seller's ON_SALE / LOCKED items BEFORE releasing locked stock
        // so banned seller's LOCKED items remain OFF_SHELF rather than returning to ON_SALE.
        List<ItemEntity> sellerActiveItems = itemMapper.selectList(
                new LambdaQueryWrapper<ItemEntity>()
                        .eq(ItemEntity::getSellerId, targetUserId)
                        .in(ItemEntity::getStatus, ItemStatus.ON_SALE, ItemStatus.LOCKED)
        );
        Set<Long> itemIdsToEvict = new LinkedHashSet<>();
        for (ItemEntity item : sellerActiveItems) {
            itemIdsToEvict.add(item.getId());
        }
        int offShelvedItems = itemMapper.offShelfActiveItemsBySeller(targetUserId);

        // 3. Force-cancel all active orders where banned user is buyer or seller,
        // releasing locked stock and notifying innocent counterparties.
        List<OrderEntity> activeOrders = orderMapper.selectList(
                new LambdaQueryWrapper<OrderEntity>()
                        .in(OrderEntity::getStatus, OrderStatus.PENDING_CONFIRM.name(), OrderStatus.MEETUP_PENDING.name())
                        .and(w -> w.eq(OrderEntity::getBuyerId, targetUserId).or().eq(OrderEntity::getSellerId, targetUserId))
        );
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
        String cancelReason = TextTruncator.truncate("交易对方账号被封禁，系统自动关闭订单：" + reason, 255);
        int cancelledOrders = 0;

        for (OrderEntity order : activeOrders) {
            int updated = orderMapper.forceCancelActiveOrder(order.getId(), cancelReason, now);
            if (updated == 1) {
                cancelledOrders++;
                itemMapper.releaseLockedStock(order.getItemId(), order.getQuantity());
                itemIdsToEvict.add(order.getItemId());
                Long counterpartyId = targetUserId.equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
                notifyAfterCommitSafely(
                        counterpartyId,
                        NotificationType.ORDER_CANCELLED,
                        "交易对方账号被封禁，订单已自动取消",
                        "订单 " + order.getOrderNo() + " 因交易对方违规封禁已自动取消，涉及库存已恢复。",
                        "ORDER",
                        order.getId()
                );
            }
        }

        for (Long itemId : itemIdsToEvict) {
            itemCacheEvictor.evictItemAfterCommit(itemId);
        }

        return new BanCascadeResult(targetUserId, offShelvedItems, cancelledOrders);
    }

    @Transactional(rollbackFor = Exception.class)
    public void unbanUser(Long adminId, Long targetUserId) {
        UserEntity target = userMapper.selectById(targetUserId);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "目标用户不存在");
        }
        if (target.getStatus() != UserStatus.BANNED) {
            return;
        }
        // Reversible unban restores login ability only; off-shelved items & cancelled orders remain untouched.
        authService.markUserUnbanned(targetUserId);
        notifyAfterCommitSafely(
                targetUserId,
                NotificationType.SYSTEM,
                "账号已解除封禁",
                "您的账号已恢复正常使用，此前自动下架的商品如需继续出售请重新编辑上架。",
                "USER",
                targetUserId
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public int forceRemoveItem(Long adminId, Long itemId, String rawReason) {
        ItemEntity item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        String reason = normalizeReason(rawReason, "商品因违规被管理员强制下架");
        itemMapper.forceRemoveItem(itemId);

        List<OrderEntity> activeOrders = orderMapper.selectList(
                new LambdaQueryWrapper<OrderEntity>()
                        .eq(OrderEntity::getItemId, itemId)
                        .in(OrderEntity::getStatus, OrderStatus.PENDING_CONFIRM.name(), OrderStatus.MEETUP_PENDING.name())
        );
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
        String cancelReason = TextTruncator.truncate("商品被管理员强制下架：" + reason, 255);
        int cancelledOrders = 0;

        for (OrderEntity order : activeOrders) {
            int updated = orderMapper.forceCancelActiveOrder(order.getId(), cancelReason, now);
            if (updated == 1) {
                cancelledOrders++;
                itemMapper.releaseLockedStock(itemId, order.getQuantity());
                notifyAfterCommitSafely(
                        order.getBuyerId(),
                        NotificationType.ORDER_CANCELLED,
                        "商品已被管理员强制下架，订单自动关闭",
                        "您预订的「" + item.getTitle() + "」（订单 " + order.getOrderNo() + "）因商品违规下架已自动关闭。",
                        "ORDER",
                        order.getId()
                );
            }
        }

        itemCacheEvictor.evictItemAfterCommit(itemId);
        notifyAfterCommitSafely(
                item.getSellerId(),
                NotificationType.SYSTEM,
                "您的商品已被管理员强制下架",
                "商品「" + item.getTitle() + "」已被管理员下架处理，原因：" + reason,
                "ITEM",
                itemId
        );
        return cancelledOrders;
    }

    @Transactional(rollbackFor = Exception.class)
    public void forceCancelOrderWithFault(Long adminId, Long orderId, Long faultUserId, String rawReason) {
        OrderEntity order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        if (faultUserId != null && !faultUserId.equals(order.getBuyerId()) && !faultUserId.equals(order.getSellerId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "违约责任人必须是该订单的买家或卖家");
        }
        if (!OrderStatus.PENDING_CONFIRM.name().equals(order.getStatus())
                && !OrderStatus.MEETUP_PENDING.name().equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅未完成订单可由管理员强制取消");
        }

        String reason = normalizeReason(rawReason, "管理员裁决强制取消订单");
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
        int updated = orderMapper.forceCancelActiveOrder(orderId, TextTruncator.truncate("管理员裁决关闭：" + reason, 255), now);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.CONFLICT, "订单状态已变更，请刷新后重试");
        }

        itemMapper.releaseLockedStock(order.getItemId(), order.getQuantity());
        if (faultUserId != null) {
            userMapper.adjustCreditScore(faultUserId, -3);
        }
        itemCacheEvictor.evictItemAfterCommit(order.getItemId());

        String buyerMsg = faultUserId != null && faultUserId.equals(order.getBuyerId())
                ? "订单 " + order.getOrderNo() + " 经管理员裁决强制关闭，判定违约扣除 3 分信用。原因：" + reason
                : "订单 " + order.getOrderNo() + " 经管理员裁决已强制关闭。原因：" + reason;
        String sellerMsg = faultUserId != null && faultUserId.equals(order.getSellerId())
                ? "订单 " + order.getOrderNo() + " 经管理员裁决强制关闭，判定违约扣除 3 分信用，库存已恢复。原因：" + reason
                : "订单 " + order.getOrderNo() + " 经管理员裁决已强制关闭，库存已恢复。原因：" + reason;

        notifyAfterCommitSafely(order.getBuyerId(), NotificationType.ORDER_CANCELLED, "管理员裁决关闭订单", buyerMsg, "ORDER", orderId);
        notifyAfterCommitSafely(order.getSellerId(), NotificationType.ORDER_CANCELLED, "管理员裁决关闭订单", sellerMsg, "ORDER", orderId);
    }

    private String normalizeReason(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return TextTruncator.truncate(raw.trim(), 200);
    }

    private void notifyAfterCommitSafely(
            Long userId,
            NotificationType type,
            String title,
            String content,
            String refType,
            Long refId
    ) {
        Runnable send = () -> {
            try {
                notificationService.notifyUser(userId, type, title, content, refType, refId);
            } catch (Exception ex) {
                log.warn("Non-fatal moderation notification failure for user {} refId {}: {}", userId, refId, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
