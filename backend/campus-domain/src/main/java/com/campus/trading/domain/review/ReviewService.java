package com.campus.trading.domain.review;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ReviewService {

    private static final int MAX_COMMENT_LENGTH = 500;
    private static final int MAX_PAGE_SIZE = 50;

    private final OrderReviewMapper orderReviewMapper;
    private final OrderMapper orderMapper;
    private final UserMapper userMapper;
    private final DfaSensitiveWordFilter sensitiveWordFilter;
    private final NotificationService notificationService;

    public ReviewService(
            OrderReviewMapper orderReviewMapper,
            OrderMapper orderMapper,
            UserMapper userMapper,
            DfaSensitiveWordFilter sensitiveWordFilter,
            NotificationService notificationService
    ) {
        this.orderReviewMapper = orderReviewMapper;
        this.orderMapper = orderMapper;
        this.userMapper = userMapper;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.notificationService = notificationService;
    }

    public static int creditDeltaForRating(int rating) {
        return switch (rating) {
            case 5 -> 2;
            case 4 -> 1;
            case 3 -> 0;
            case 1, 2 -> -3;
            default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "评分必须为 1 至 5 星");
        };
    }

    public static int positiveIncrementForRating(int rating) {
        creditDeltaForRating(rating);
        return rating >= 4 ? 1 : 0;
    }

    @Transactional
    public OrderReviewData createReview(Long reviewerId, Long orderId, int rating, String rawComment) {
        int creditDelta = creditDeltaForRating(rating);
        int positiveIncrement = positiveIncrementForRating(rating);
        String comment = normalizeAndValidateComment(rawComment);

        OrderEntity order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        boolean isBuyer = reviewerId.equals(order.getBuyerId());
        boolean isSeller = reviewerId.equals(order.getSellerId());
        if (!isBuyer && !isSeller) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅订单双方可以提交评价");
        }
        if (!OrderStatus.COMPLETED.name().equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "仅已完成订单支持评价");
        }

        Long revieweeId = isBuyer ? order.getSellerId() : order.getBuyerId();
        Long existingCount = orderReviewMapper.selectCount(new LambdaQueryWrapper<OrderReviewEntity>()
                .eq(OrderReviewEntity::getOrderId, orderId)
                .eq(OrderReviewEntity::getReviewerId, reviewerId));
        if (existingCount != null && existingCount > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "您已评价过该订单");
        }

        OrderReviewEntity entity = new OrderReviewEntity();
        entity.setOrderId(orderId);
        entity.setReviewerId(reviewerId);
        entity.setRevieweeId(revieweeId);
        entity.setRating(rating);
        entity.setComment(comment);
        entity.setCreatedAt(LocalDateTime.now(OrderService.APP_ZONE));

        try {
            orderReviewMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "您已评价过该订单");
        }

        int updatedUser = userMapper.applyReviewMetrics(revieweeId, creditDelta, positiveIncrement);
        if (updatedUser != 1) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "被评价用户不存在");
        }

        Map<Long, UserEntity> users = loadUsers(Set.of(reviewerId, revieweeId));
        String reviewerNickname = nicknameOf(users.get(reviewerId), reviewerId);
        String revieweeNickname = nicknameOf(users.get(revieweeId), revieweeId);

        notificationService.notifyUser(
                revieweeId,
                NotificationType.ORDER_REVIEWED,
                "收到一条新的交易评价",
                reviewerNickname + " 对订单 " + order.getOrderNo() + " 给出了 " + rating + " 星评价",
                "ORDER",
                orderId
        );

        return new OrderReviewData(
                entity.getId(),
                entity.getOrderId(),
                entity.getReviewerId(),
                reviewerNickname,
                entity.getRevieweeId(),
                revieweeNickname,
                entity.getRating(),
                entity.getComment(),
                entity.getCreatedAt()
        );
    }

    public List<OrderReviewData> listOrderReviews(Long requesterId, boolean isAdmin, Long orderId) {
        OrderEntity order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        if (!isAdmin && !requesterId.equals(order.getBuyerId()) && !requesterId.equals(order.getSellerId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该订单评价");
        }
        List<OrderReviewEntity> entities = orderReviewMapper.selectList(
                new LambdaQueryWrapper<OrderReviewEntity>()
                        .eq(OrderReviewEntity::getOrderId, orderId)
                        .orderByAsc(OrderReviewEntity::getCreatedAt)
                        .orderByAsc(OrderReviewEntity::getId)
        );
        if (entities.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = new HashSet<>();
        for (OrderReviewEntity e : entities) {
            userIds.add(e.getReviewerId());
            userIds.add(e.getRevieweeId());
        }
        Map<Long, UserEntity> users = loadUsers(userIds);
        return entities.stream()
                .map(e -> new OrderReviewData(
                        e.getId(),
                        e.getOrderId(),
                        e.getReviewerId(),
                        nicknameOf(users.get(e.getReviewerId()), e.getReviewerId()),
                        e.getRevieweeId(),
                        nicknameOf(users.get(e.getRevieweeId()), e.getRevieweeId()),
                        e.getRating(),
                        e.getComment(),
                        e.getCreatedAt()
                ))
                .toList();
    }

    public UserReputationData getUserReputation(Long userId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        UserEntity target = userMapper.selectById(userId);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }

        Page<OrderReviewEntity> paged = orderReviewMapper.selectPage(
                new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<OrderReviewEntity>()
                        .eq(OrderReviewEntity::getRevieweeId, userId)
                        .orderByDesc(OrderReviewEntity::getCreatedAt)
                        .orderByDesc(OrderReviewEntity::getId)
        );

        Set<Long> reviewerIds = new HashSet<>();
        for (OrderReviewEntity e : paged.getRecords()) {
            reviewerIds.add(e.getReviewerId());
        }
        Map<Long, UserEntity> reviewers = loadUsers(reviewerIds);
        String targetNickname = nicknameOf(target, userId);

        List<OrderReviewData> records = paged.getRecords().stream()
                .map(e -> new OrderReviewData(
                        e.getId(),
                        e.getOrderId(),
                        e.getReviewerId(),
                        nicknameOf(reviewers.get(e.getReviewerId()), e.getReviewerId()),
                        userId,
                        targetNickname,
                        e.getRating(),
                        e.getComment(),
                        e.getCreatedAt()
                ))
                .toList();

        int creditScore = target.getCreditScore() != null ? target.getCreditScore() : 100;
        int positiveReviews = target.getPositiveReviews() != null ? target.getPositiveReviews() : 0;
        int totalReviews = target.getTotalReviews() != null ? target.getTotalReviews() : 0;
        double positiveRate = totalReviews == 0
                ? 100.0
                : Math.round(positiveReviews * 1000.0 / totalReviews) / 10.0;

        return new UserReputationData(
                userId,
                targetNickname,
                creditScore,
                positiveReviews,
                totalReviews,
                positiveRate,
                new PageResult<>(records, paged.getTotal(), safePage, safeSize)
        );
    }

    private String normalizeAndValidateComment(String rawComment) {
        if (rawComment == null) {
            return null;
        }
        String trimmed = rawComment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_COMMENT_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "评价内容不能超过 500 字");
        }
        if (sensitiveWordFilter.containsSensitiveWord(trimmed)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "评价内容包含敏感词");
        }
        return trimmed;
    }

    private Map<Long, UserEntity> loadUsers(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        List<UserEntity> found = userMapper.selectByIds(userIds);
        Map<Long, UserEntity> map = new HashMap<>();
        if (found != null) {
            for (UserEntity u : found) {
                map.put(u.getId(), u);
            }
        }
        return map;
    }

    private String nicknameOf(UserEntity user, Long id) {
        return user != null && user.getNickname() != null ? user.getNickname() : "用户#" + id;
    }
}
