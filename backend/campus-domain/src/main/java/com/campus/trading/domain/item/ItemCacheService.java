package com.campus.trading.domain.item;

import com.campus.trading.common.lock.RedisLuaDistributedLock;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Service
@Primary
public class ItemCacheService implements ItemCacheEvictor {

    private static final Logger log = LoggerFactory.getLogger(ItemCacheService.class);

    public static final String NULL_SENTINEL = "__NULL__";
    public static final String VIEW_DELTA_HASH_KEY = "cache:item:views:delta";
    public static final String HOT_ZSET_KEY = "cache:item:hot:zset";

    private static final Duration BASE_TTL = Duration.ofMinutes(30);
    private static final int MAX_JITTER_SECONDS = 300;
    private static final Duration NULL_TTL = Duration.ofMinutes(2);
    private static final Duration LOCK_TTL = Duration.ofSeconds(5);

    private final StringRedisTemplate cacheRedisTemplate;
    private final RedisLuaDistributedLock distributedLock;
    private final ObjectMapper objectMapper;
    private final DefaultRedisScript<List> drainHashScript;

    public ItemCacheService(
            @Qualifier("cacheRedisTemplate") StringRedisTemplate cacheRedisTemplate,
            RedisLuaDistributedLock distributedLock,
            ObjectMapper objectMapper
    ) {
        this.cacheRedisTemplate = cacheRedisTemplate;
        this.distributedLock = distributedLock;
        this.objectMapper = objectMapper;
        this.drainHashScript = new DefaultRedisScript<>();
        this.drainHashScript.setLocation(new ClassPathResource("lua/drain_hash.lua"));
        this.drainHashScript.setResultType(List.class);
    }

    public static String detailKey(Long itemId) {
        return "cache:item:detail:" + itemId;
    }

    public Optional<ItemCacheSnapshot> getOrLoad(Long itemId, Supplier<Optional<ItemCacheSnapshot>> loader) {
        String key = detailKey(itemId);
        Optional<Optional<ItemCacheSnapshot>> initialHit = readFromCache(key);
        if (initialHit.isPresent()) {
            return initialHit.get();
        }

        String lockKey = "lock:cache:item:" + itemId;
        for (int attempt = 0; attempt < 3; attempt++) {
            Optional<String> lockToken = distributedLock.tryLock(lockKey, LOCK_TTL);
            if (lockToken.isPresent()) {
                try {
                    Optional<Optional<ItemCacheSnapshot>> doubleCheck = readFromCache(key);
                    if (doubleCheck.isPresent()) {
                        return doubleCheck.get();
                    }
                    Optional<ItemCacheSnapshot> loaded = loader.get();
                    writeToCache(key, loaded);
                    return loaded;
                } finally {
                    distributedLock.unlock(lockKey, lockToken.get());
                }
            }
            try {
                Thread.sleep(30L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
            Optional<Optional<ItemCacheSnapshot>> retryHit = readFromCache(key);
            if (retryHit.isPresent()) {
                return retryHit.get();
            }
        }
        return loader.get();
    }

    public void recordView(Long itemId) {
        try {
            String member = String.valueOf(itemId);
            cacheRedisTemplate.opsForHash().increment(VIEW_DELTA_HASH_KEY, member, 1L);
            cacheRedisTemplate.opsForZSet().incrementScore(HOT_ZSET_KEY, member, 1.0d);
        } catch (Exception ex) {
            log.warn("Failed to record view in redis-cache for item {}: {}", itemId, ex.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Map<Long, Long> drainViewDeltas() {
        List<Object> flat = cacheRedisTemplate.execute(drainHashScript, List.of(VIEW_DELTA_HASH_KEY));
        Map<Long, Long> deltas = new LinkedHashMap<>();
        if (flat == null || flat.isEmpty()) {
            return deltas;
        }
        for (int i = 0; i + 1 < flat.size(); i += 2) {
            try {
                Long itemId = Long.parseLong(String.valueOf(flat.get(i)));
                Long delta = Long.parseLong(String.valueOf(flat.get(i + 1)));
                if (delta > 0) {
                    deltas.put(itemId, delta);
                }
            } catch (NumberFormatException ignored) {
                // Skip malformed entry
            }
        }
        return deltas;
    }

    public List<Long> getHotItemIds(int limit) {
        int safeLimit = Math.min(50, Math.max(1, limit));
        try {
            Set<String> raw = cacheRedisTemplate.opsForZSet().reverseRange(HOT_ZSET_KEY, 0, safeLimit - 1L);
            if (raw == null || raw.isEmpty()) {
                return List.of();
            }
            List<Long> ids = new ArrayList<>(raw.size());
            for (String member : raw) {
                try {
                    ids.add(Long.parseLong(member));
                } catch (NumberFormatException ignored) {
                    // ignore malformed member
                }
            }
            return ids;
        } catch (Exception ex) {
            log.warn("Failed to read hot ranking from redis-cache: {}", ex.getMessage());
            return List.of();
        }
    }

    public void removeFromHot(Long itemId) {
        try {
            cacheRedisTemplate.opsForZSet().remove(HOT_ZSET_KEY, String.valueOf(itemId));
        } catch (Exception ex) {
            log.warn("Failed to remove item {} from hot ZSet: {}", itemId, ex.getMessage());
        }
    }

    @Override
    public void evictItemAfterCommit(Long itemId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(itemId);
                }
            });
        } else {
            evictNow(itemId);
        }
    }

    private void evictNow(Long itemId) {
        try {
            cacheRedisTemplate.delete(detailKey(itemId));
        } catch (Exception ex) {
            log.warn("Failed to evict item detail cache for item {}: {}", itemId, ex.getMessage());
        }
    }

    private Optional<Optional<ItemCacheSnapshot>> readFromCache(String key) {
        try {
            String raw = cacheRedisTemplate.opsForValue().get(key);
            if (raw == null) {
                return Optional.empty();
            }
            if (NULL_SENTINEL.equals(raw)) {
                return Optional.of(Optional.empty());
            }
            return Optional.of(Optional.of(objectMapper.readValue(raw, ItemCacheSnapshot.class)));
        } catch (Exception ex) {
            log.warn("Failed to parse cached item payload for key {}: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    private void writeToCache(String key, Optional<ItemCacheSnapshot> loaded) {
        try {
            if (loaded.isEmpty()) {
                cacheRedisTemplate.opsForValue().set(key, NULL_SENTINEL, NULL_TTL);
                return;
            }
            long jitterSec = ThreadLocalRandom.current().nextLong(0, MAX_JITTER_SECONDS + 1L);
            Duration ttl = BASE_TTL.plusSeconds(jitterSec);
            cacheRedisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(loaded.get()), ttl);
        } catch (Exception ex) {
            log.warn("Failed to populate cache for key {}: {}", key, ex.getMessage());
        }
    }
}
