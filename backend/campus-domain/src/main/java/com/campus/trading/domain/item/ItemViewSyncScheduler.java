package com.campus.trading.domain.item;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@ConditionalOnProperty(prefix = "app.item", name = "view-sync-enabled", havingValue = "true", matchIfMissing = true)
public class ItemViewSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(ItemViewSyncScheduler.class);

    private final ItemCacheService itemCacheService;
    private final ItemMapper itemMapper;

    public ItemViewSyncScheduler(ItemCacheService itemCacheService, ItemMapper itemMapper) {
        this.itemCacheService = itemCacheService;
        this.itemMapper = itemMapper;
    }

    @Scheduled(fixedDelayString = "${app.item.view-sync-interval-ms:60000}")
    public void flushViewDeltas() {
        Map<Long, Long> deltas = itemCacheService.drainViewDeltas();
        if (deltas.isEmpty()) {
            return;
        }
        int synced = 0;
        for (Map.Entry<Long, Long> entry : deltas.entrySet()) {
            try {
                itemMapper.incrementViewCount(entry.getKey(), entry.getValue());
                synced++;
            } catch (Exception ex) {
                log.warn("Failed to flush view count delta {} for item {}, re-queuing: {}", entry.getValue(), entry.getKey(), ex.getMessage());
                itemCacheService.requeueViewDelta(entry.getKey(), entry.getValue());
            }
        }
        log.debug("Flushed view counts for {} items", synced);
    }
}
