package com.campus.trading.common.idempotent;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
public class IdempotencyTokenService {

    private static final String KEY_PREFIX = "idem:token:";
    private static final Duration DEFAULT_TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate stateRedisTemplate;
    private final DefaultRedisScript<Long> consumeScript;

    public IdempotencyTokenService(@Qualifier("stateRedisTemplate") StringRedisTemplate stateRedisTemplate) {
        this.stateRedisTemplate = stateRedisTemplate;
        this.consumeScript = new DefaultRedisScript<>();
        this.consumeScript.setLocation(new ClassPathResource("lua/consume_idempotency_token.lua"));
        this.consumeScript.setResultType(Long.class);
    }

    public String issueToken(Long userId) {
        String token = UUID.randomUUID().toString();
        stateRedisTemplate.opsForValue().set(KEY_PREFIX + token, String.valueOf(userId), DEFAULT_TTL);
        return token;
    }

    public boolean consumeToken(String token, Long userId) {
        if (token == null || token.isBlank() || userId == null) {
            return false;
        }
        Long consumed = stateRedisTemplate.execute(consumeScript, List.of(KEY_PREFIX + token), String.valueOf(userId));
        return consumed != null && consumed > 0;
    }
}
