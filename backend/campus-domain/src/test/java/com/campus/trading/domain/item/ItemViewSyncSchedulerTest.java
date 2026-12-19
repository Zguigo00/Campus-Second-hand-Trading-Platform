package com.campus.trading.domain.item;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemViewSyncSchedulerTest {

    @Mock
    private ItemCacheService itemCacheService;

    @Mock
    private ItemMapper itemMapper;

    @Test
    void requeuesViewDeltaWhenMysqlIncrementFails() {
        Map<Long, Long> deltas = new LinkedHashMap<>();
        deltas.put(11L, 7L);
        deltas.put(10L, 4L);
        when(itemCacheService.drainViewDeltas()).thenReturn(deltas);
        when(itemMapper.incrementViewCount(11L, 7L)).thenReturn(1);
        when(itemMapper.incrementViewCount(10L, 4L)).thenThrow(new RuntimeException("DB timeout"));

        ItemViewSyncScheduler scheduler = new ItemViewSyncScheduler(itemCacheService, itemMapper);
        scheduler.flushViewDeltas();

        verify(itemCacheService).requeueViewDelta(10L, 4L);
        verify(itemCacheService, never()).requeueViewDelta(11L, 7L);
        verify(itemMapper).incrementViewCount(11L, 7L);
    }
}
