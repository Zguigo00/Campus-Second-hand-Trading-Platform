package com.campus.trading.domain.item;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.mockito.Mockito.doThrow;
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
        when(itemCacheService.drainViewDeltas()).thenReturn(Map.of(10L, 4L, 11L, 7L));
        doThrow(new RuntimeException("DB timeout")).when(itemMapper).incrementViewCount(10L, 4L);

        ItemViewSyncScheduler scheduler = new ItemViewSyncScheduler(itemCacheService, itemMapper);
        scheduler.flushViewDeltas();

        verify(itemCacheService).requeueViewDelta(10L, 4L);
        verify(itemCacheService, never()).requeueViewDelta(11L, 7L);
        verify(itemMapper).incrementViewCount(11L, 7L);
    }
}
