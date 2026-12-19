package com.campus.trading.domain.report;

import java.time.LocalDateTime;
import java.util.List;

public record ReportData(
        Long id,
        Long reporterId,
        String reporterNickname,
        ReportTargetType targetType,
        Long targetId,
        String targetSummary,
        Long targetOwnerId,
        String reason,
        String detail,
        List<String> evidenceUrls,
        ReportStatus status,
        Long handledBy,
        String resolutionNote,
        LocalDateTime handledAt,
        LocalDateTime createdAt
) {
}
