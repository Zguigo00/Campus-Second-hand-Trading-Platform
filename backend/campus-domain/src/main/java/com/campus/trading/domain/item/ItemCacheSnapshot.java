package com.campus.trading.domain.item;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ItemCacheSnapshot(
        Long id,
        Long sellerId,
        String sellerNickname,
        Integer sellerCreditScore,
        Long categoryId,
        Long collegeId,
        Long pickupPointId,
        String title,
        String description,
        BigDecimal price,
        BigDecimal originalPrice,
        ItemCondition itemCondition,
        ItemStatus status,
        Integer stock,
        Integer lockedStock,
        Long viewCount,
        List<String> imageKeys,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) { }
