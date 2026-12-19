package com.campus.trading.domain.item;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ItemCacheSnapshot(
        Long id,
        Long sellerId,
        String sellerNickname,
        Integer sellerCreditScore,
        Long categoryId,
        Long collegeId,
        Long pickupPointId,
        String pickupLocation,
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
