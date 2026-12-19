package com.campus.trading.domain.event;

import com.campus.trading.domain.order.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@Component
@ConditionalOnProperty(prefix = "app.order", name = "schedulers-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);
    private static final int BATCH_SIZE = 50;
    private static final int MAX_RETRIES = 10;

    private final OutboxEventMapper outboxEventMapper;
    private final DomainEventPublisher domainEventPublisher;

    public OutboxRelayScheduler(OutboxEventMapper outboxEventMapper, DomainEventPublisher domainEventPublisher) {
        this.outboxEventMapper = outboxEventMapper;
        this.domainEventPublisher = domainEventPublisher;
    }

    @Scheduled(fixedDelayString = "${app.order.outbox-poll-interval-ms:5000}")
    public void relayPendingEvents() {
        List<OutboxEventEntity> pending = outboxEventMapper.findPendingBatch(LocalDateTime.now(OrderService.APP_ZONE), BATCH_SIZE);
        if (pending.isEmpty()) {
            return;
        }
        for (OutboxEventEntity event : pending) {
            try {
                Instant executeAt = event.getExecuteAt().atZone(OrderService.APP_ZONE).toInstant();
                domainEventPublisher.publishDelayed(
                        event.getEventType(),
                        event.getAggregateId(),
                        event.getPayload(),
                        executeAt
                );
                outboxEventMapper.markSent(event.getId());
            } catch (Exception ex) {
                int nextAttempt = (event.getRetryCount() != null ? event.getRetryCount() : 0) + 1;
                if (nextAttempt >= MAX_RETRIES) {
                    log.error("Outbox event {} ({}:{}) exhausted {} retries and moved to FAILED: {}",
                            event.getId(), event.getEventType(), event.getAggregateId(), MAX_RETRIES, ex.getMessage());
                } else {
                    log.warn("Failed to relay outbox event {} ({}:{}, attempt {}/{}): {}",
                            event.getId(), event.getEventType(), event.getAggregateId(), nextAttempt, MAX_RETRIES, ex.getMessage());
                }
                outboxEventMapper.markRetryOrFailed(event.getId(), MAX_RETRIES, truncate(ex.getMessage(), 240));
            }
        }
    }

    private String truncate(String msg, int max) {
        if (msg == null) {
            return "unknown error";
        }
        return msg.length() <= max ? msg : msg.substring(0, max);
    }
}
