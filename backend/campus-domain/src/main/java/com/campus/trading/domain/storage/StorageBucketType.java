package com.campus.trading.domain.storage;

public enum StorageBucketType {
    PUBLIC_ITEMS("items"),
    PRIVATE_EVIDENCE("reports");

    private final String keyPrefix;

    StorageBucketType(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }
}
