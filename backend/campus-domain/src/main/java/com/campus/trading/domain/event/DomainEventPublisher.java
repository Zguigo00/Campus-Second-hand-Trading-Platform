package com.campus.trading.domain.event;

import java.time.Instant;

public interface DomainEventPublisher {

    void publishDelayed(String eventType, String aggregateId, String payloadJson, Instant executeAt);
}
