package com.campus.trading.domain.media;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campus.trading.domain.storage.StorageBucketType;

import java.time.LocalDateTime;

@TableName("media_uploads")
public class MediaUploadEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerUserId;
    private StorageBucketType bucketType;
    private String objectKey;
    private String contentType;
    private Long contentLength;
    private Boolean bound;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public StorageBucketType getBucketType() { return bucketType; }
    public void setBucketType(StorageBucketType bucketType) { this.bucketType = bucketType; }
    public String getObjectKey() { return objectKey; }
    public void setObjectKey(String objectKey) { this.objectKey = objectKey; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public Long getContentLength() { return contentLength; }
    public void setContentLength(Long contentLength) { this.contentLength = contentLength; }
    public Boolean getBound() { return bound; }
    public void setBound(Boolean bound) { this.bound = bound; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
