package com.campus.trading.domain.event;

public enum OutboxEventStatus {
    PENDING,
    SENT,
    FAILED
}
