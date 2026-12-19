package com.campus.trading.domain.media;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.storage.PresignedUploadResult;
import com.campus.trading.domain.storage.StorageBucketType;
import com.campus.trading.domain.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MediaUploadService {

    private static final Logger log = LoggerFactory.getLogger(MediaUploadService.class);
    private static final Duration MAX_UNBOUND_BIND_AGE = Duration.ofHours(23);

    private final MediaUploadMapper mediaUploadMapper;
    private final StorageService storageService;

    public MediaUploadService(MediaUploadMapper mediaUploadMapper, StorageService storageService) {
        this.mediaUploadMapper = mediaUploadMapper;
        this.storageService = storageService;
    }

    public PresignedUploadResult requestUpload(
            Long userId,
            StorageBucketType bucketType,
            String contentType,
            long contentLength
    ) {
        PresignedUploadResult presigned = storageService.generatePresignedPut(
                bucketType, userId, contentType, contentLength
        );

        MediaUploadEntity record = new MediaUploadEntity();
        record.setOwnerUserId(userId);
        record.setBucketType(bucketType);
        record.setObjectKey(presigned.objectKey());
        record.setContentType(presigned.contentType());
        record.setContentLength(contentLength);
        record.setBound(false);
        record.setCreatedAt(LocalDateTime.now(AuthService.APP_ZONE));
        mediaUploadMapper.insert(record);

        return presigned;
    }

    @Transactional(rollbackFor = Exception.class)
    public void validateAndBindKeys(Long userId, StorageBucketType expectedBucket, List<String> objectKeys) {
        if (objectKeys == null || objectKeys.isEmpty()) {
            return;
        }
        Set<String> uniqueKeys = new LinkedHashSet<>();
        for (String key : objectKeys) {
            if (key == null || key.isBlank()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "Image object key must not be blank");
            }
            uniqueKeys.add(key.trim());
        }

        List<MediaUploadEntity> records = mediaUploadMapper.selectList(
                new LambdaQueryWrapper<MediaUploadEntity>().in(MediaUploadEntity::getObjectKey, uniqueKeys)
        );
        Map<String, MediaUploadEntity> byKey = records.stream()
                .collect(Collectors.toMap(MediaUploadEntity::getObjectKey, Function.identity(), (a, b) -> a));

        LocalDateTime bindCutoff = LocalDateTime.now(AuthService.APP_ZONE).minus(MAX_UNBOUND_BIND_AGE);

        for (String key : uniqueKeys) {
            MediaUploadEntity record = byKey.get(key);
            if (record == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "Unknown or expired uploaded media key");
            }
            if (!userId.equals(record.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Uploaded media key does not belong to current user");
            }
            if (record.getBucketType() != expectedBucket) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "Uploaded media key bucket mismatch");
            }
            if (!Boolean.TRUE.equals(record.getBound())
                    && record.getCreatedAt() != null
                    && record.getCreatedAt().isBefore(bindCutoff)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "Uploaded media key has expired, please re-upload");
            }
        }

        List<Long> unboundIds = records.stream()
                .filter(r -> !Boolean.TRUE.equals(r.getBound()))
                .map(MediaUploadEntity::getId)
                .toList();

        if (!unboundIds.isEmpty()) {
            mediaUploadMapper.update(
                    null,
                    new UpdateWrapper<MediaUploadEntity>()
                            .in("id", unboundIds)
                            .set("bound", true)
            );
        }
    }

    public int cleanupExpiredOrphans(Duration olderThan) {
        LocalDateTime cutoff = LocalDateTime.now(AuthService.APP_ZONE).minus(olderThan);
        List<MediaUploadEntity> orphans = mediaUploadMapper.selectList(
                new LambdaQueryWrapper<MediaUploadEntity>()
                        .eq(MediaUploadEntity::getBound, false)
                        .lt(MediaUploadEntity::getCreatedAt, cutoff)
                        .last("LIMIT 100")
        );
        int deletedCount = 0;
        for (MediaUploadEntity orphan : orphans) {
            try {
                int claimed = mediaUploadMapper.delete(new QueryWrapper<MediaUploadEntity>()
                        .eq("id", orphan.getId())
                        .eq("bound", false));
                if (claimed == 0) {
                    continue;
                }
                storageService.deleteObject(orphan.getBucketType(), orphan.getObjectKey());
                deletedCount++;
            } catch (Exception ex) {
                log.warn("Failed to cleanup orphan media object {}: {}", orphan.getObjectKey(), ex.getMessage());
            }
        }
        return deletedCount;
    }
}
