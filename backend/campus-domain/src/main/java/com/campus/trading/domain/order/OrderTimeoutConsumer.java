package com.campus.trading.domain.order;

import com.campus.trading.domain.event.OutboxEventType;
import com.campus.trading.domain.event.OutboxRedisDelayPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Component
@ConditionalOnProperty(prefix = "app.order", name = "schedulers-enabled", havingValue = "true", matchIfMissing = true)
public class OrderTimeoutConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutConsumer.class);
    private static final int BATCH_SIZE = 50;
    private static final long REQUEUE_BACKOFF_MS = 15_000L;

    private final Optional<OutboxRedisDelayPublisher> redisDelayPublisher;
    private final OrderService orderService;
    private final OrderMapper orderMapper;

    public OrderTimeoutConsumer(
            Optional<OutboxRedisDelayPublisher> redisDelayPublisher,
            OrderService orderService,
            OrderMapper orderMapper
    ) {
        this.redisDelayPublisher = redisDelayPublisher;
        this.orderService = orderService;
        this.orderMapper = orderMapper;
    }

    @Scheduled(fixedDelayString = "${app.order.delay-poll-interval-ms:3000}")
    public void pollDelayQueue() {
        if (redisDelayPublisher.isEmpty()) {
            return;
        }
        OutboxRedisDelayPublisher publisher = redisDelayPublisher.get();
        long nowMs = System.currentTimeMillis();
        List<String> dueMembers;
        try {
            dueMembers = publisher.popDueMembers(nowMs, BATCH_SIZE);
        } catch (Exception ex) {
            log.warn("Failed to poll redis-state delay queue (DB fallback remains active): {}", ex.getMessage());
            return;
        }
        for (String member : dueMembers) {
            String[] parts = member.split(":", 2);
            if (parts.length != 2) {
                log.warn("Ignoring malformed delay queue member: {}", member);
                continue;
            }
            OrderStatus expectedStatus = resolveExpectedStatus(parts[0]);
            if (expectedStatus == null) {
                log.warn("Ignoring unknown delay event type: {}", parts[0]);
                continue;
            }
            Long orderId;
            try {
                orderId = Long.parseLong(parts[1]);
            } catch (NumberFormatException nfe) {
                log.warn("Ignoring non-numeric order id in delay member: {}", member);
                continue;
            }
            try {
                boolean cancelled = orderService.cancelExpiredOrder(orderId, expectedStatus);
                if (cancelled) {
                    log.info("Auto-cancelled expired order {} from status {}", orderId, expectedStatus);
                }
            } catch (Exception ex) {
                log.warn("Failed to cancel expired order {}, re-queuing member {}: {}", orderId, member, ex.getMessage());
                try {
                    publisher.requeueMember(member, System.currentTimeMillis() + REQUEUE_BACKOFF_MS);
                } catch (Exception requeueEx) {
                    log.warn("Failed to re-queue member {}: {}", member, requeueEx.getMessage());
                }
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.order.db-fallback-interval-ms:60000}")
    public void scanExpiredOrdersFallback() {
        List<OrderEntity> expiredOrders = orderMapper.findExpiredOrders(LocalDateTime.now(OrderService.APP_ZONE), BATCH_SIZE);
        for (OrderEntity order : expiredOrders) {
            try {
                OrderStatus expectedStatus = OrderStatus.valueOf(order.getStatus());
                boolean cancelled = orderService.cancelExpiredOrder(order.getId(), expectedStatus);
                if (cancelled) {
                    log.info("DB fallback auto-cancelled expired order {} from status {}", order.getId(), expectedStatus);
                }
            } catch (Exception ex) {
                log.warn("DB fallback failed to cancel expired order {}: {}", order.getId(), ex.getMessage());
            }
        }
    }

    private OrderStatus resolveExpectedStatus(String eventType) {
        if (OutboxEventType.ORDER_CONFIRM_TIMEOUT.name().equals(eventType)) {
            return OrderStatus.PENDING_CONFIRM;
        }
        if (OutboxEventType.ORDER_MEETUP_TIMEOUT.name().equals(eventType)) {
            return OrderStatus.MEETUP_PENDING;
        }
        return null;
    }
}
