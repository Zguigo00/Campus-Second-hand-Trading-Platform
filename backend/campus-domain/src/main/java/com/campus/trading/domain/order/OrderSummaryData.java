package com.campus.trading.domain.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderSummaryData(
        Long id,
        String orderNo,
        Long itemId,
        String itemTitle,
        String itemCoverUrl,
        Long buyerId,
        String buyerNickname,
        Long sellerId,
        String sellerNickname,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal totalPrice,
        OrderStatus status,
        Long pickupPointId,
        String pickupLocation,
        String pickupPointName,
        LocalDateTime confirmExpireAt,
        LocalDateTime meetupExpireAt,
        Long cancelRequestedBy,
        LocalDateTime createdAt
) {
}
