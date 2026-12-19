package com.campus.trading.domain.media;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConditionalOnProperty(prefix = "app.media", name = "orphan-cleanup-enabled", havingValue = "true", matchIfMissing = true)
public class MediaOrphanCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(MediaOrphanCleanupScheduler.class);

    private final MediaUploadService mediaUploadService;

    public MediaOrphanCleanupScheduler(MediaUploadService mediaUploadService) {
        this.mediaUploadService = mediaUploadService;
    }

    @Scheduled(fixedDelayString = "${app.media.orphan-cleanup-interval-ms:3600000}")
    public void cleanup() {
        int cleaned = mediaUploadService.cleanupExpiredOrphans(Duration.ofHours(24));
        if (cleaned > 0) {
            log.info("Cleaned up {} expired orphan media uploads", cleaned);
        }
    }
}
