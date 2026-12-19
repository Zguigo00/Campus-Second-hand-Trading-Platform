package com.campus.trading.domain.governance;

public record BanCascadeResult(
        Long userId,
        int offShelvedItems,
        int cancelledOrders
) {
}
