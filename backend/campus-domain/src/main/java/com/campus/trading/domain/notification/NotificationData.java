package com.campus.trading.domain.notification;

import java.time.LocalDateTime;

public record NotificationData(
        Long id,
        NotificationType type,
        String title,
        String content,
        String refType,
        Long refId,
        boolean read,
        LocalDateTime createdAt
) {
}
