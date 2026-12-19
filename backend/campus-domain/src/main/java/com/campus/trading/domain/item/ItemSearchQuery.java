package com.campus.trading.domain.item;

import java.math.BigDecimal;

public record ItemSearchQuery(
        Long categoryId,
        Long collegeId,
        Long pickupPointId,
        ItemCondition condition,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        String keyword,
        SortBy sortBy,
        int page,
        int size
) {
    public enum SortBy {
        LATEST,
        PRICE_ASC,
        PRICE_DESC,
        HOT
    }
}
