package com.campus.trading.domain.item;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ItemSummaryData(
        Long id,
        Long sellerId,
        Long categoryId,
        Long collegeId,
        Long pickupPointId,
        String pickupLocation,
        String title,
        BigDecimal price,
        BigDecimal originalPrice,
        ItemCondition itemCondition,
        ItemStatus status,
        Integer stock,
        Integer lockedStock,
        Long viewCount,
        String coverImageUrl,
        LocalDateTime createdAt
) { }
