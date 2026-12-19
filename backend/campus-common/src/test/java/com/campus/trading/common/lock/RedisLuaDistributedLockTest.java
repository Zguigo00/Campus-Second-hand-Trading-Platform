package com.campus.trading.common.lock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisLuaDistributedLockTest {

    @Mock
    private StringRedisTemplate stateRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    private RedisLuaDistributedLock lock;

    @BeforeEach
    void setUp() {
        lenient().when(stateRedisTemplate.opsForValue()).thenReturn(valueOps);
        lock = new RedisLuaDistributedLock(stateRedisTemplate);
    }

    @Test
    void returnsUniqueTokenWhenLockAcquiredAndEmptyWhenHeld() {
        when(valueOps.setIfAbsent(eq("lock:item:1"), anyString(), eq(Duration.ofSeconds(10))))
                .thenReturn(Boolean.TRUE)
                .thenReturn(Boolean.FALSE);

        Optional<String> first = lock.tryLock("lock:item:1", Duration.ofSeconds(10));
        Optional<String> second = lock.tryLock("lock:item:1", Duration.ofSeconds(10));

        assertThat(first).isPresent();
        assertThat(first.get()).isNotBlank();
        assertThat(second).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void unlockExecutesLuaCompareAndDeleteScriptAndRespectsOwnership() {
        when(stateRedisTemplate.execute(any(RedisScript.class), eq(List.of("lock:item:1")), eq("owner-a")))
                .thenReturn(1L);
        when(stateRedisTemplate.execute(any(RedisScript.class), eq(List.of("lock:item:1")), eq("wrong-owner")))
                .thenReturn(0L);

        assertThat(lock.unlock("lock:item:1", "owner-a")).isTrue();
        assertThat(lock.unlock("lock:item:1", "wrong-owner")).isFalse();
    }
}
