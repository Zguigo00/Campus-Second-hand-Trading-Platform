package com.campus.trading.domain.storage;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class S3StorageServiceTest {

    @Mock
    private S3Client s3Client;

    @Mock
    private S3Presigner s3Presigner;

    private S3StorageService storageService;

    @BeforeEach
    void setUp() {
        StorageProperties props = new StorageProperties();
        props.setPublicBucket("campus-items-public");
        props.setPrivateBucket("campus-evidence-private");
        props.setPublicBaseUrl("https://img.campus.example.com");
        storageService = new S3StorageService(props, s3Client, s3Presigner);
    }

    @Test
    void rejectsDisallowedMimeTypesIncludingSvgAndHtml() {
        assertThatThrownBy(() -> storageService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 12L, "image/svg+xml", 1024))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        assertThatThrownBy(() -> storageService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 12L, "text/html", 1024))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void rejectsZeroNegativeOrOversizedUploads() {
        assertThatThrownBy(() -> storageService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 12L, "image/png", 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        assertThatThrownBy(() -> storageService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 12L, "image/jpeg", 5L * 1024 * 1024 + 1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void generatesScopedPrefixesAndMimeDerivedExtensionsForBothBuckets() throws Exception {
        PresignedPutObjectRequest mockedPut = mock(PresignedPutObjectRequest.class);
        when(mockedPut.url()).thenReturn(URI.create("https://r2.example.com/signed-put").toURL());
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(mockedPut);

        PresignedUploadResult itemUpload = storageService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 12L, "image/webp", 2048);
        assertThat(itemUpload.objectKey()).startsWith("items/12/").endsWith(".webp");
        assertThat(itemUpload.publicUrl()).isEqualTo("https://img.campus.example.com/" + itemUpload.objectKey());

        PresignedUploadResult evidenceUpload = storageService.generatePresignedPut(StorageBucketType.PRIVATE_EVIDENCE, 12L, "image/png", 4096);
        assertThat(evidenceUpload.objectKey()).startsWith("reports/12/").endsWith(".png");
        assertThat(evidenceUpload.publicUrl()).isNull();
    }

    @Test
    void presignedGetAllowsPrivateBucketAndRejectsPublicOrPathTraversalKeys() throws Exception {
        PresignedGetObjectRequest mockedGet = mock(PresignedGetObjectRequest.class);
        when(mockedGet.url()).thenReturn(URI.create("https://r2.example.com/signed-get").toURL());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(mockedGet);

        String url = storageService.generatePresignedGet(StorageBucketType.PRIVATE_EVIDENCE, "reports/12/202612/abc.png", Duration.ofMinutes(5));
        assertThat(url).isEqualTo("https://r2.example.com/signed-get");

        assertThatThrownBy(() -> storageService.generatePresignedGet(StorageBucketType.PUBLIC_ITEMS, "items/12/a.png", Duration.ofMinutes(5)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        assertThatThrownBy(() -> storageService.generatePresignedGet(StorageBucketType.PRIVATE_EVIDENCE, "../secret.png", Duration.ofMinutes(5)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void realR2PresignerSignsOnlyBrowserCompatibleHeadersWithoutChecksumParams() {
        StorageProperties r2Props = new StorageProperties();
        r2Props.setEndpoint("https://00000000000000000000000000000000.r2.cloudflarestorage.com");
        r2Props.setRegion("auto");
        r2Props.setAccessKey("test-access-key");
        r2Props.setSecretKey("test-secret-key");
        r2Props.setPublicBucket("campus-items-public");
        r2Props.setPrivateBucket("campus-evidence-private");
        r2Props.setPublicBaseUrl("https://img.campus.example.com");
        r2Props.setPathStyleAccess(false);

        S3StorageConfig cfg = new S3StorageConfig();
        try (S3Presigner realPresigner = cfg.s3Presigner(r2Props)) {
            S3StorageService realService = new S3StorageService(r2Props, s3Client, realPresigner);
            PresignedUploadResult result = realService.generatePresignedPut(StorageBucketType.PUBLIC_ITEMS, 7L, "image/jpeg", 12345L);
            assertThat(result.uploadUrl())
                    .startsWith("https://campus-items-public.00000000000000000000000000000000.r2.cloudflarestorage.com/items/7/")
                    .contains("X-Amz-SignedHeaders=content-length%3Bcontent-type%3Bhost")
                    .doesNotContain("x-amz-checksum");
        }
    }
}
