package com.campus.trading.domain.chat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ChatSessionData(
        Long id,
        Long itemId,
        String itemTitle,
        String itemCoverUrl,
        BigDecimal itemPrice,
        Long buyerId,
        Long sellerId,
        Long counterpartyId,
        String counterpartyNickname,
        Integer counterpartyCreditScore,
        String lastMessagePreview,
        LocalDateTime lastMessageAt,
        long unreadCount
) {
}
