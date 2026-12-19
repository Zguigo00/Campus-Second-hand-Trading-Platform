package com.campus.trading.domain.order;

public record PlaceOrderCommand(
        Long itemId,
        int quantity,
        Long pickupPointId,
        String meetupTimeNote
) {
}
