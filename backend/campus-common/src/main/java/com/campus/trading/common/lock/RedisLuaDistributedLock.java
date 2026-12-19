package com.campus.trading.common.lock;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class RedisLuaDistributedLock {

    private final StringRedisTemplate stateRedisTemplate;
    private final DefaultRedisScript<Long> unlockScript;

    public RedisLuaDistributedLock(@Qualifier("stateRedisTemplate") StringRedisTemplate stateRedisTemplate) {
        this.stateRedisTemplate = stateRedisTemplate;
        this.unlockScript = new DefaultRedisScript<>();
        this.unlockScript.setLocation(new ClassPathResource("lua/unlock.lua"));
        this.unlockScript.setResultType(Long.class);
    }

    public Optional<String> tryLock(String key, Duration ttl) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = stateRedisTemplate.opsForValue().setIfAbsent(key, token, ttl);
        return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
    }

    public boolean unlock(String key, String ownerToken) {
        if (ownerToken == null || ownerToken.isBlank()) {
            return false;
        }
        Long deleted = stateRedisTemplate.execute(unlockScript, List.of(key), ownerToken);
        return deleted != null && deleted > 0;
    }
}
