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
    public static final String DELAY_RETRY_HASH_KEY = "delay:orders:retry";
    public static final String DELAY_DLQ_KEY = "delay:orders:dlq";
    private static final int MAX_BATCH_SIZE = 500;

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
        int clamped = Math.min(MAX_BATCH_SIZE, Math.max(1, batchSize));
        List<Object> raw = stateRedisTemplate.execute(
                popDueScript,
                List.of(DELAY_QUEUE_KEY),
                String.valueOf(nowEpochMs),
                String.valueOf(clamped)
        );
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        return raw.stream().map(String::valueOf).toList();
    }

    public boolean requeueOrMoveToDlq(String member, long retryAtEpochMs, int maxRetries) {
        Long attempts = stateRedisTemplate.opsForHash().increment(DELAY_RETRY_HASH_KEY, member, 1L);
        if (attempts != null && attempts >= maxRetries) {
            stateRedisTemplate.opsForZSet().add(DELAY_DLQ_KEY, member, (double) System.currentTimeMillis());
            stateRedisTemplate.opsForHash().delete(DELAY_RETRY_HASH_KEY, member);
            return false;
        }
        stateRedisTemplate.opsForZSet().add(DELAY_QUEUE_KEY, member, (double) retryAtEpochMs);
        return true;
    }

    public void clearRetryCount(String member) {
        stateRedisTemplate.opsForHash().delete(DELAY_RETRY_HASH_KEY, member);
    }
}
