package com.campus.trading.domain.storage;

public record PresignedUploadResult(
        String objectKey,
        String uploadUrl,
        String publicUrl,
        String contentType,
        long expiresInSeconds
) { }
