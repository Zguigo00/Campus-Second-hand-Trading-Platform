package com.campus.trading.domain.storage;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class S3StorageService implements StorageService {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyyMM");
    private static final Map<String, String> ALLOWED_MIME_TO_EXT = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp"
    );

    private final StorageProperties properties;
    private final S3Client s3Client;
    private final S3Presigner s3Presigner;

    public S3StorageService(StorageProperties properties, S3Client s3Client, S3Presigner s3Presigner) {
        this.properties = properties;
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
    }

    @Override
    public PresignedUploadResult generatePresignedPut(
            StorageBucketType bucketType,
            Long ownerUserId,
            String contentType,
            long contentLength
    ) {
        if (bucketType == null || ownerUserId == null || ownerUserId <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Invalid storage upload target");
        }
        String normalizedMime = contentType != null ? contentType.trim().toLowerCase(Locale.ROOT) : "";
        String extension = ALLOWED_MIME_TO_EXT.get(normalizedMime);
        if (extension == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Unsupported image content type");
        }
        if (contentLength <= 0 || contentLength > properties.getMaxFileBytes()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Image size must be between 1 byte and 5MB");
        }

        String month = YearMonth.now(ZoneOffset.UTC).format(MONTH_FMT);
        String objectKey = bucketType.getKeyPrefix() + "/" + ownerUserId + "/" + month + "/"
                + UUID.randomUUID().toString().replace("-", "") + "." + extension;
        String bucket = resolveBucket(bucketType);

        PutObjectRequest putReq = PutObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .contentType(normalizedMime)
                .contentLength(contentLength)
                .build();

        PutObjectPresignRequest presignReq = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(properties.getPresignPutTtlSeconds()))
                .putObjectRequest(putReq)
                .build();

        PresignedPutObjectRequest presigned = s3Presigner.presignPutObject(presignReq);
        String publicUrl = bucketType == StorageBucketType.PUBLIC_ITEMS ? buildPublicUrl(objectKey) : null;

        return new PresignedUploadResult(
                objectKey,
                presigned.url().toString(),
                publicUrl,
                normalizedMime,
                properties.getPresignPutTtlSeconds()
        );
    }

    @Override
    public String generatePresignedGet(StorageBucketType bucketType, String objectKey, Duration ttl) {
        if (bucketType != StorageBucketType.PRIVATE_EVIDENCE) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Presigned GET is only for private buckets");
        }
        validateObjectKey(bucketType, objectKey);
        Duration effectiveTtl = (ttl == null || ttl.isNegative() || ttl.isZero())
                ? Duration.ofMinutes(5)
                : ttl;

        GetObjectRequest getReq = GetObjectRequest.builder()
                .bucket(resolveBucket(bucketType))
                .key(objectKey)
                .build();
        GetObjectPresignRequest presignReq = GetObjectPresignRequest.builder()
                .signatureDuration(effectiveTtl)
                .getObjectRequest(getReq)
                .build();

        PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignReq);
        return presigned.url().toString();
    }

    @Override
    public void deleteObject(StorageBucketType bucketType, String objectKey) {
        validateObjectKey(bucketType, objectKey);
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(resolveBucket(bucketType))
                .key(objectKey)
                .build());
    }

    @Override
    public String buildPublicUrl(String objectKey) {
        validateObjectKey(StorageBucketType.PUBLIC_ITEMS, objectKey);
        String base = properties.getPublicBaseUrl();
        if (base.endsWith("/")) {
            return base + objectKey;
        }
        return base + "/" + objectKey;
    }

    private String resolveBucket(StorageBucketType bucketType) {
        return bucketType == StorageBucketType.PUBLIC_ITEMS
                ? properties.getPublicBucket()
                : properties.getPrivateBucket();
    }

    private void validateObjectKey(StorageBucketType bucketType, String objectKey) {
        if (bucketType == null || objectKey == null || objectKey.isBlank()
                || objectKey.contains("..") || objectKey.startsWith("/")
                || !objectKey.startsWith(bucketType.getKeyPrefix() + "/")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Invalid storage object key");
        }
    }
}
