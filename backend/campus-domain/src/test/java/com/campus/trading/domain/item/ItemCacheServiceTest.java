package com.campus.trading.domain.item;

import com.campus.trading.common.lock.RedisLuaDistributedLock;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemCacheServiceTest {

    @Mock
    private StringRedisTemplate cacheRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private HashOperations<String, Object, Object> hashOps;

    @Mock
    private ZSetOperations<String, String> zSetOps;

    @Mock
    private RedisLuaDistributedLock distributedLock;

    private ObjectMapper objectMapper;
    private ItemCacheService cacheService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        lenient().when(cacheRedisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(cacheRedisTemplate.opsForHash()).thenReturn(hashOps);
        lenient().when(cacheRedisTemplate.opsForZSet()).thenReturn(zSetOps);
        cacheService = new ItemCacheService(cacheRedisTemplate, distributedLock, objectMapper);
    }

    @Test
    void cacheHitReturnsSnapshotWithoutCallingLoader() throws Exception {
        ItemCacheSnapshot snapshot = sampleSnapshot(101L, ItemStatus.ON_SALE);
        String json = objectMapper.writeValueAsString(snapshot);
        when(valueOps.get(ItemCacheService.detailKey(101L))).thenReturn(json);

        AtomicInteger dbCalls = new AtomicInteger();
        Optional<ItemCacheSnapshot> result = cacheService.getOrLoad(101L, () -> {
            dbCalls.incrementAndGet();
            return Optional.empty();
        });

        assertThat(result).isPresent();
        assertThat(result.get().title()).isEqualTo("数据结构教材");
        assertThat(dbCalls.get()).isZero();
    }

    @Test
    void missingItemWritesShortNullSentinelAndShortCircuitsSubsequentProbes() {
        when(valueOps.get(ItemCacheService.detailKey(999L)))
                .thenReturn(null)
                .thenReturn(null)
                .thenReturn(ItemCacheService.NULL_SENTINEL);
        when(distributedLock.tryLock(eq("lock:cache:item:999"), any(Duration.class)))
                .thenReturn(Optional.of("lock-tok-1"));

        AtomicInteger dbCalls = new AtomicInteger();
        Optional<ItemCacheSnapshot> first = cacheService.getOrLoad(999L, () -> {
            dbCalls.incrementAndGet();
            return Optional.empty();
        });
        Optional<ItemCacheSnapshot> second = cacheService.getOrLoad(999L, () -> {
            dbCalls.incrementAndGet();
            return Optional.empty();
        });

        assertThat(first).isEmpty();
        assertThat(second).isEmpty();
        assertThat(dbCalls.get()).isEqualTo(1);
        verify(valueOps).set(eq(ItemCacheService.detailKey(999L)), eq(ItemCacheService.NULL_SENTINEL), eq(Duration.ofMinutes(2)));
        verify(distributedLock).unlock("lock:cache:item:999", "lock-tok-1");
    }

    @Test
    void cacheMissRebuildsUnderMutexLockWithRandomJitterTtlAgainstAvalanche() {
        when(valueOps.get(ItemCacheService.detailKey(102L))).thenReturn(null);
        when(distributedLock.tryLock(eq("lock:cache:item:102"), any(Duration.class)))
                .thenReturn(Optional.of("lock-tok-2"));

        ItemCacheSnapshot snapshot = sampleSnapshot(102L, ItemStatus.ON_SALE);
        Optional<ItemCacheSnapshot> loaded = cacheService.getOrLoad(102L, () -> Optional.of(snapshot));

        assertThat(loaded).isPresent();
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOps).set(eq(ItemCacheService.detailKey(102L)), anyString(), ttlCaptor.capture());
        assertThat(ttlCaptor.getValue())
                .isGreaterThanOrEqualTo(Duration.ofMinutes(30))
                .isLessThanOrEqualTo(Duration.ofMinutes(35));
        verify(distributedLock).unlock("lock:cache:item:102", "lock-tok-2");
    }

    @Test
    @SuppressWarnings("unchecked")
    void drainViewDeltasAtomicallyDrainsViaLuaScript() {
        when(cacheRedisTemplate.execute(any(RedisScript.class), anyList()))
                .thenReturn(List.of("101", "5", "102", "12"));

        Map<Long, Long> deltas = cacheService.drainViewDeltas();

        assertThat(deltas).containsEntry(101L, 5L).containsEntry(102L, 12L);
    }

    @Test
    void evictOutsideActiveTransactionDeletesCacheKeyImmediately() {
        cacheService.evictItemAfterCommit(105L);
        verify(cacheRedisTemplate).delete(ItemCacheService.detailKey(105L));
    }

    @Test
    void failsOpenToDatabaseWhenStateRedisLockThrowsException() {
        when(valueOps.get(ItemCacheService.detailKey(106L))).thenReturn(null);
        when(distributedLock.tryLock(eq("lock:cache:item:106"), any(Duration.class)))
                .thenThrow(new RuntimeException("redis-state down"));

        ItemCacheSnapshot snapshot = sampleSnapshot(106L, ItemStatus.ON_SALE);
        Optional<ItemCacheSnapshot> result = cacheService.getOrLoad(106L, () -> Optional.of(snapshot));

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo(106L);
    }

    @Test
    void requeueViewDeltaPushesFailedDeltaBackToRedisHash() {
        cacheService.requeueViewDelta(107L, 8L);
        verify(hashOps).increment(ItemCacheService.VIEW_DELTA_HASH_KEY, "107", 8L);
    }

    private ItemCacheSnapshot sampleSnapshot(Long id, ItemStatus status) {
        return new ItemCacheSnapshot(
                id, 10L, "张三", 100,
                1L, 1L, 1L, "图书馆南门",
                "数据结构教材", "九成新", new BigDecimal("22.00"), new BigDecimal("49.00"),
                ItemCondition.LIKE_NEW, status, 1, 0, 15L,
                List.of("items/10/202612/a.jpg"),
                LocalDateTime.now(), LocalDateTime.now()
        );
    }
}
