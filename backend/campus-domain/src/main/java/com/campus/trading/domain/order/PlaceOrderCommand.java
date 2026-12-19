package com.campus.trading.domain.order;

public record PlaceOrderCommand(
        Long itemId,
        int quantity,
        Long pickupPointId,
        String pickupLocation,
        String meetupTimeNote
) {
    public PlaceOrderCommand(Long itemId, int quantity, Long pickupPointId, String meetupTimeNote) {
        this(itemId, quantity, pickupPointId, null, meetupTimeNote);
    }
}
