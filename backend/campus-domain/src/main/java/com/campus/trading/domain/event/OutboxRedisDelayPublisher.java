package com.campus.trading.domain.event;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

@Component
@ConditionalOnProperty(prefix = "app.messaging", name = "mode", havingValue = "redis", matchIfMissing = true)
public class OutboxRedisDelayPublisher implements DomainEventPublisher {

    public static final String DELAY_QUEUE_KEY = "delay:orders:timeout";

    private final StringRedisTemplate stateRedisTemplate;
    private final DefaultRedisScript<List> popDueScript;

    public OutboxRedisDelayPublisher(@Qualifier("stateRedisTemplate") StringRedisTemplate stateRedisTemplate) {
        this.stateRedisTemplate = stateRedisTemplate;
        this.popDueScript = new DefaultRedisScript<>();
        this.popDueScript.setLocation(new ClassPathResource("lua/pop_due_delay_events.lua"));
        this.popDueScript.setResultType(List.class);
    }

    @Override
    public void publishDelayed(String eventType, String aggregateId, String payloadJson, Instant executeAt) {
        String member = eventType + ":" + aggregateId;
        stateRedisTemplate.opsForZSet().add(DELAY_QUEUE_KEY, member, (double) executeAt.toEpochMilli());
    }

    @SuppressWarnings("unchecked")
    public List<String> popDueMembers(long nowEpochMs, int batchSize) {
        List<Object> raw = stateRedisTemplate.execute(
                popDueScript,
                List.of(DELAY_QUEUE_KEY),
                String.valueOf(nowEpochMs),
                String.valueOf(batchSize)
        );
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        return raw.stream().map(String::valueOf).toList();
    }

    public void requeueMember(String member, long retryAtEpochMs) {
        stateRedisTemplate.opsForZSet().add(DELAY_QUEUE_KEY, member, (double) retryAtEpochMs);
    }
}
