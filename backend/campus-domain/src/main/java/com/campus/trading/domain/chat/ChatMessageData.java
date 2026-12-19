package com.campus.trading.domain.chat;

import java.time.LocalDateTime;

public record ChatMessageData(
        Long id,
        Long sessionId,
        Long senderId,
        Long receiverId,
        String content,
        boolean read,
        LocalDateTime createdAt
) {
}
