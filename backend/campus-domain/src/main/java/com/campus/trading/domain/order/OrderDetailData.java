package com.campus.trading.domain.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderDetailData(
        Long id,
        String orderNo,
        Long itemId,
        String itemTitle,
        String itemCoverUrl,
        Long buyerId,
        String buyerNickname,
        Integer buyerCreditScore,
        Long sellerId,
        String sellerNickname,
        Integer sellerCreditScore,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal totalPrice,
        OrderStatus status,
        Long pickupPointId,
        String pickupLocation,
        String pickupPointName,
        String meetupTimeNote,
        LocalDateTime confirmExpireAt,
        LocalDateTime meetupExpireAt,
        Long cancelRequestedBy,
        String cancelReason,
        LocalDateTime cancelRequestedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        LocalDateTime createdAt
) {
}
