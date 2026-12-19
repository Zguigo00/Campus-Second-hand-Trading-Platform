package com.campus.trading.api.controller;

import com.campus.trading.api.dto.media.PresignUploadRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.media.MediaUploadService;
import com.campus.trading.domain.storage.PresignedUploadResult;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/media")
public class MediaController {

    private final MediaUploadService mediaUploadService;

    public MediaController(MediaUploadService mediaUploadService) {
        this.mediaUploadService = mediaUploadService;
    }

    @PostMapping("/presign-upload")
    @RateLimit(prefix = "media:presign", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 30)
    public Result<PresignedUploadResult> presignUpload(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody PresignUploadRequest request
    ) {
        PresignedUploadResult result = mediaUploadService.requestUpload(
                principal.userId(),
                request.bucketType(),
                request.contentType(),
                request.contentLength()
        );
        return Result.ok(result);
    }
}
