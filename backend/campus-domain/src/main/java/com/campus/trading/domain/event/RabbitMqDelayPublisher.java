package com.campus.trading.domain.event;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Optional local/RabbitMQ-profile delayed event publisher using TTL + Dead Letter Exchange (DLX).
 * Production defaults to {@link OutboxRedisDelayPublisher} to stay within 2C2G ECS memory budgets.
 */
@Component
@ConditionalOnProperty(prefix = "app.messaging", name = "mode", havingValue = "rabbitmq")
public class RabbitMqDelayPublisher implements DomainEventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final String delayExchange;
    private final String delayRoutingKey;

    public RabbitMqDelayPublisher(
            RabbitTemplate rabbitTemplate,
            @Value("${app.messaging.rabbitmq.delay-exchange:campus.order.delay.exchange}") String delayExchange,
            @Value("${app.messaging.rabbitmq.delay-routing-key:order.timeout.delay}") String delayRoutingKey
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.delayExchange = delayExchange;
        this.delayRoutingKey = delayRoutingKey;
    }

    @Override
    public void publishDelayed(String eventType, String aggregateId, String payloadJson, Instant executeAt) {
        long delayMs = Math.max(0L, Duration.between(Instant.now(), executeAt).toMillis());
        rabbitTemplate.convertAndSend(delayExchange, delayRoutingKey, payloadJson, message -> {
            message.getMessageProperties().setExpiration(String.valueOf(delayMs));
            message.getMessageProperties().setHeader("eventType", eventType);
            message.getMessageProperties().setHeader("aggregateId", aggregateId);
            return message;
        });
    }
}
