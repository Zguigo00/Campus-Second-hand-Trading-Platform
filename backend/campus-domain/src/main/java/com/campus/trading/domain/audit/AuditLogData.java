package com.campus.trading.domain.audit;

import java.time.LocalDateTime;

public record AuditLogData(
        Long id,
        Long operatorId,
        String operatorNickname,
        String action,
        String targetType,
        String targetId,
        String summary,
        String clientIp,
        LocalDateTime createdAt
) {
}
