package com.campus.trading.domain.media;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.domain.storage.PresignedUploadResult;
import com.campus.trading.domain.storage.StorageBucketType;
import com.campus.trading.domain.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaUploadServiceTest {

    @Mock
    private MediaUploadMapper mediaUploadMapper;

    @Mock
    private StorageService storageService;

    private MediaUploadService service;

    @BeforeEach
    void setUp() {
        service = new MediaUploadService(mediaUploadMapper, storageService);
    }

    @Test
    void requestUploadRecordsUnboundMetadataAndReturnsPresignedPut() {
        PresignedUploadResult presigned = new PresignedUploadResult(
                "items/10/202612/abc.png",
                "https://r2.example.com/put",
                "https://img.example.com/items/10/202612/abc.png",
                "image/png",
                300L
        );
        when(storageService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 10L, "image/png", 2048L))
                .thenReturn(presigned);

        PresignedUploadResult result = service.requestUpload(10L, StorageBucketType.PUBLIC_ITEMS, "image/png", 2048L);

        assertThat(result).isEqualTo(presigned);
        ArgumentCaptor<MediaUploadEntity> captor = ArgumentCaptor.forClass(MediaUploadEntity.class);
        verify(mediaUploadMapper).insert(captor.capture());
        assertThat(captor.getValue().getOwnerUserId()).isEqualTo(10L);
        assertThat(captor.getValue().getBucketType()).isEqualTo(StorageBucketType.PUBLIC_ITEMS);
        assertThat(captor.getValue().getObjectKey()).isEqualTo("items/10/202612/abc.png");
        assertThat(captor.getValue().getBound()).isFalse();
    }

    @Test
    void validateAndBindKeysRejectsAnotherUsersUploadedKey() {
        MediaUploadEntity victimUpload = uploadRecord(1L, 99L, StorageBucketType.PUBLIC_ITEMS, "items/99/202612/v.png", false);
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of(victimUpload));

        assertThatThrownBy(() -> service.validateAndBindKeys(10L, StorageBucketType.PUBLIC_ITEMS, List.of("items/99/202612/v.png")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        verify(mediaUploadMapper, never()).update(any(), any());
    }

    @Test
    void validateAndBindKeysRejectsUnregisteredOrWrongBucketKeys() {
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.validateAndBindKeys(10L, StorageBucketType.PUBLIC_ITEMS, List.of("items/10/202612/ghost.png")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        MediaUploadEntity privateEvidence = uploadRecord(2L, 10L, StorageBucketType.PRIVATE_EVIDENCE, "reports/10/202612/e.png", false);
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of(privateEvidence));

        assertThatThrownBy(() -> service.validateAndBindKeys(10L, StorageBucketType.PUBLIC_ITEMS, List.of("reports/10/202612/e.png")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void validateAndBindKeysMarksOwnedValidKeysAsBound() {
        MediaUploadEntity img1 = uploadRecord(1L, 10L, StorageBucketType.PUBLIC_ITEMS, "items/10/202612/1.jpg", false);
        MediaUploadEntity img2 = uploadRecord(2L, 10L, StorageBucketType.PUBLIC_ITEMS, "items/10/202612/2.png", true);
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of(img1, img2));

        service.validateAndBindKeys(10L, StorageBucketType.PUBLIC_ITEMS, List.of("items/10/202612/1.jpg", "items/10/202612/2.png"));

        verify(mediaUploadMapper).update(eq(null), any());
    }

    @Test
    void cleanupExpiredOrphansDeletesFromStorageAndDbAndContinuesOnSingleFailure() {
        MediaUploadEntity orphan1 = uploadRecord(1L, 10L, StorageBucketType.PUBLIC_ITEMS, "items/10/202612/o1.jpg", false);
        MediaUploadEntity orphan2 = uploadRecord(2L, 11L, StorageBucketType.PRIVATE_EVIDENCE, "reports/11/202612/o2.png", false);
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of(orphan1, orphan2));
        when(mediaUploadMapper.delete(any())).thenReturn(1, 1);
        doThrow(new RuntimeException("S3 transient failure"))
                .when(storageService).deleteObject(StorageBucketType.PUBLIC_ITEMS, "items/10/202612/o1.jpg");

        int cleaned = service.cleanupExpiredOrphans(Duration.ofHours(24));

        assertThat(cleaned).isEqualTo(1);
        verify(storageService).deleteObject(StorageBucketType.PRIVATE_EVIDENCE, "reports/11/202612/o2.png");
    }

    @Test
    void cleanupSkipsStorageDeleteWhenRecordWasBoundConcurrently() {
        MediaUploadEntity racing = uploadRecord(3L, 10L, StorageBucketType.PUBLIC_ITEMS, "items/10/202612/live.jpg", false);
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of(racing));
        when(mediaUploadMapper.delete(any())).thenReturn(0);

        int cleaned = service.cleanupExpiredOrphans(Duration.ofHours(24));

        assertThat(cleaned).isZero();
        verify(storageService, never()).deleteObject(any(), any());
    }

    @Test
    void validateAndBindKeysRejectsExpiredUnboundUploadOlderThan23Hours() {
        MediaUploadEntity staleUnbound = uploadRecord(4L, 10L, StorageBucketType.PUBLIC_ITEMS, "items/10/202612/old.jpg", false);
        staleUnbound.setCreatedAt(LocalDateTime.now().minusHours(24));
        when(mediaUploadMapper.selectList(any())).thenReturn(List.of(staleUnbound));

        assertThatThrownBy(() -> service.validateAndBindKeys(10L, StorageBucketType.PUBLIC_ITEMS, List.of("items/10/202612/old.jpg")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    private MediaUploadEntity uploadRecord(Long id, Long ownerId, StorageBucketType bucket, String key, boolean bound) {
        MediaUploadEntity entity = new MediaUploadEntity();
        entity.setId(id);
        entity.setOwnerUserId(ownerId);
        entity.setBucketType(bucket);
        entity.setObjectKey(key);
        entity.setContentType("image/png");
        entity.setContentLength(1024L);
        entity.setBound(bound);
        entity.setCreatedAt(LocalDateTime.now().minusMinutes(5));
        return entity;
    }
}
