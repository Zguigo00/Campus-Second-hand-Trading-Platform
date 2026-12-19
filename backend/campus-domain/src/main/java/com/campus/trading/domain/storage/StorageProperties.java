package com.campus.trading.domain.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

    private String endpoint = "http://localhost:9000";
    private String region = "auto";
    private String accessKey = "minioadmin";
    private String secretKey = "minioadmin123";
    private String publicBucket = "campus-items-public";
    private String privateBucket = "campus-evidence-private";
    private String publicBaseUrl = "http://localhost:9000/campus-items-public";
    private boolean pathStyleAccess = true;
    private long maxFileBytes = 5L * 1024 * 1024;
    private long presignPutTtlSeconds = 300L;

    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getAccessKey() { return accessKey; }
    public void setAccessKey(String accessKey) { this.accessKey = accessKey; }
    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
    public String getPublicBucket() { return publicBucket; }
    public void setPublicBucket(String publicBucket) { this.publicBucket = publicBucket; }
    public String getPrivateBucket() { return privateBucket; }
    public void setPrivateBucket(String privateBucket) { this.privateBucket = privateBucket; }
    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
    public boolean isPathStyleAccess() { return pathStyleAccess; }
    public void setPathStyleAccess(boolean pathStyleAccess) { this.pathStyleAccess = pathStyleAccess; }
    public long getMaxFileBytes() { return maxFileBytes; }
    public void setMaxFileBytes(long maxFileBytes) { this.maxFileBytes = maxFileBytes; }
    public long getPresignPutTtlSeconds() { return presignPutTtlSeconds; }
    public void setPresignPutTtlSeconds(long presignPutTtlSeconds) { this.presignPutTtlSeconds = presignPutTtlSeconds; }
}
