package com.campus.trading.api.dto.media;

import com.campus.trading.domain.storage.StorageBucketType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PresignUploadRequest(
        @NotNull StorageBucketType bucketType,
        @NotBlank String contentType,
        @Min(1) @Max(5 * 1024 * 1024) long contentLength
) { }
