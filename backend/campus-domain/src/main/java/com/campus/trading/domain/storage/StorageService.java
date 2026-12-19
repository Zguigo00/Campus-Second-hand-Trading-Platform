package com.campus.trading.domain.storage;

import java.time.Duration;

public interface StorageService {

    PresignedUploadResult generatePresignedPut(
            StorageBucketType bucketType,
            Long ownerUserId,
            String contentType,
            long contentLength
    );

    String generatePresignedGet(
            StorageBucketType bucketType,
            String objectKey,
            Duration ttl
    );

    void deleteObject(StorageBucketType bucketType, String objectKey);

    String buildPublicUrl(String objectKey);
}
