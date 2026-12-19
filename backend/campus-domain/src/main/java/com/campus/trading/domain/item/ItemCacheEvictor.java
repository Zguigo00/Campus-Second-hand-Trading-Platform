package com.campus.trading.domain.item;

public interface ItemCacheEvictor {
    void evictItemAfterCommit(Long itemId);
}
