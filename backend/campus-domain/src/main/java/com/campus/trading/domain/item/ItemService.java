package com.campus.trading.domain.item;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.media.MediaUploadService;
import com.campus.trading.domain.storage.StorageBucketType;
import com.campus.trading.domain.storage.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
public class ItemService {

    private static final int MAX_IMAGES = 9;
    private static final int MAX_PICKUP_LOCATION_LENGTH = 100;

    private final ItemMapper itemMapper;
    private final ItemImageMapper itemImageMapper;
    private final MediaUploadService mediaUploadService;
    private final DfaSensitiveWordFilter sensitiveWordFilter;
    private final StorageService storageService;
    private final ItemCacheEvictor cacheEvictor;

    public ItemService(
            ItemMapper itemMapper,
            ItemImageMapper itemImageMapper,
            MediaUploadService mediaUploadService,
            DfaSensitiveWordFilter sensitiveWordFilter,
            StorageService storageService,
            ItemCacheEvictor cacheEvictor
    ) {
        this.itemMapper = itemMapper;
        this.itemImageMapper = itemImageMapper;
        this.mediaUploadService = mediaUploadService;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.storageService = storageService;
        this.cacheEvictor = cacheEvictor;
    }

    @Transactional(rollbackFor = Exception.class)
    public ItemDetailData createItem(Long sellerId, CreateItemCommand cmd) {
        String normalizedDesc = cmd.description() != null ? cmd.description().trim() : "";
        String normalizedPickupLocation = normalizeNullableTrim(cmd.pickupLocation());
        ItemCondition resolvedCondition = cmd.itemCondition() != null ? cmd.itemCondition() : ItemCondition.LIKE_NEW;
        int resolvedStock = cmd.stock() != null ? cmd.stock() : 1;
        List<String> keys = cmd.imageKeys() != null
                ? cmd.imageKeys().stream().map(k -> k == null ? "" : k.trim()).toList()
                : List.of();

        validateCommonFields(cmd.title(), normalizedDesc, normalizedPickupLocation, cmd.categoryId(), cmd.price(), cmd.originalPrice(), resolvedStock, keys);
        mediaUploadService.validateAndBindKeys(sellerId, StorageBucketType.PUBLIC_ITEMS, keys);

        LocalDateTime now = LocalDateTime.now(AuthService.APP_ZONE);
        ItemEntity item = new ItemEntity();
        item.setSellerId(sellerId);
        item.setCategoryId(cmd.categoryId());
        item.setCollegeId(cmd.collegeId());
        item.setPickupPointId(cmd.pickupPointId());
        item.setPickupLocation(normalizedPickupLocation);
        item.setTitle(cmd.title().trim());
        item.setDescription(normalizedDesc);
        item.setPrice(cmd.price());
        item.setOriginalPrice(cmd.originalPrice());
        item.setItemCondition(resolvedCondition);
        item.setStatus(ItemStatus.ON_SALE);
        item.setStock(resolvedStock);
        item.setLockedStock(0);
        item.setViewCount(0L);
        item.setCoverImageKey(keys.isEmpty() ? null : keys.get(0));
        item.setVersion(0);
        item.setCreatedAt(now);
        item.setUpdatedAt(now);

        itemMapper.insert(item);
        saveImages(item.getId(), keys, now);
        cacheEvictor.evictItemAfterCommit(item.getId());

        return toDetailData(item, keys);
    }

    @Transactional(rollbackFor = Exception.class)
    public ItemDetailData updateItem(Long sellerId, Long itemId, UpdateItemCommand cmd) {
        ItemEntity item = requireOwnedItem(sellerId, itemId);
        if (item.getStatus() == ItemStatus.SOLD || item.getStatus() == ItemStatus.REMOVED) {
            throw new BusinessException(ErrorCode.CONFLICT, "Item in terminal state cannot be modified");
        }
        String normalizedDesc = cmd.description() != null ? cmd.description().trim() : "";
        String existingDesc = item.getDescription() != null ? item.getDescription() : "";
        String normalizedPickupLocation = normalizeNullableTrim(cmd.pickupLocation());
        String existingPickupLocation = normalizeNullableTrim(item.getPickupLocation());
        ItemCondition resolvedCondition = cmd.itemCondition() != null
                ? cmd.itemCondition()
                : (item.getItemCondition() != null ? item.getItemCondition() : ItemCondition.LIKE_NEW);
        List<String> newKeys = cmd.imageKeys() != null
                ? cmd.imageKeys().stream().map(k -> k == null ? "" : k.trim()).toList()
                : List.of();
        List<String> existingKeys = itemImageMapper.selectList(new LambdaQueryWrapper<ItemImageEntity>()
                        .eq(ItemImageEntity::getItemId, itemId)
                        .orderByAsc(ItemImageEntity::getSortOrder, ItemImageEntity::getId))
                .stream()
                .map(ItemImageEntity::getObjectKey)
                .toList();

        boolean hasActiveLockedOrders = item.getLockedStock() != null && item.getLockedStock() > 0;
        LocalDateTime now = LocalDateTime.now(AuthService.APP_ZONE);

        if (hasActiveLockedOrders) {
            if (cmd.stock() == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "Stock is required");
            }
            boolean coreChanged = !Objects.equals(item.getTitle(), cmd.title() != null ? cmd.title().trim() : null)
                    || !Objects.equals(existingDesc, normalizedDesc)
                    || cmd.price() == null || item.getPrice().compareTo(cmd.price()) != 0
                    || !sameNullableDecimal(item.getOriginalPrice(), cmd.originalPrice())
                    || item.getItemCondition() != resolvedCondition
                    || !Objects.equals(item.getCategoryId(), cmd.categoryId())
                    || (cmd.collegeId() != null && !Objects.equals(item.getCollegeId(), cmd.collegeId()))
                    || (cmd.pickupPointId() != null && !Objects.equals(item.getPickupPointId(), cmd.pickupPointId()))
                    || !Objects.equals(existingPickupLocation, normalizedPickupLocation)
                    || !existingKeys.equals(newKeys);
            if (coreChanged) {
                throw new BusinessException(ErrorCode.CONFLICT, "Cannot edit item details while active orders exist");
            }
            if (cmd.stock() < item.getStock()) {
                throw new BusinessException(ErrorCode.CONFLICT, "Cannot decrease stock while active orders exist");
            }
            ItemStatus nextStatus = (item.getStatus() == ItemStatus.LOCKED && cmd.stock() > 0)
                    ? ItemStatus.ON_SALE
                    : item.getStatus();

            ItemEntity patch = new ItemEntity();
            patch.setId(itemId);
            patch.setVersion(item.getVersion());
            patch.setStock(cmd.stock());
            patch.setStatus(nextStatus);
            patch.setOriginalPrice(item.getOriginalPrice());
            patch.setUpdatedAt(now);

            requireOptimisticUpdate(patch);

            item.setStock(cmd.stock());
            item.setStatus(nextStatus);
            item.setUpdatedAt(now);
            cacheEvictor.evictItemAfterCommit(itemId);
            return toDetailData(item, existingKeys);
        }

        int resolvedStock = cmd.stock() != null ? cmd.stock() : 1;
        validateCommonFields(cmd.title(), normalizedDesc, normalizedPickupLocation, cmd.categoryId(), cmd.price(), cmd.originalPrice(), resolvedStock, newKeys);
        mediaUploadService.validateAndBindKeys(sellerId, StorageBucketType.PUBLIC_ITEMS, newKeys);

        String nextTitle = cmd.title().trim();
        String nextCoverImageKey = newKeys.isEmpty() ? null : newKeys.get(0);
        int affected = itemMapper.updateEditableFields(
                itemId,
                cmd.categoryId(),
                cmd.collegeId(),
                cmd.pickupPointId(),
                normalizedPickupLocation,
                nextTitle,
                normalizedDesc,
                cmd.price(),
                cmd.originalPrice(),
                resolvedCondition,
                resolvedStock,
                nextCoverImageKey,
                now,
                item.getVersion()
        );
        if (affected != 1) {
            throw new BusinessException(ErrorCode.CONFLICT, "Item was modified concurrently, please retry");
        }

        if (!existingKeys.equals(newKeys)) {
            itemImageMapper.delete(new LambdaQueryWrapper<ItemImageEntity>().eq(ItemImageEntity::getItemId, itemId));
            saveImages(itemId, newKeys, now);
        }

        item.setCategoryId(cmd.categoryId());
        item.setCollegeId(cmd.collegeId());
        item.setPickupPointId(cmd.pickupPointId());
        item.setPickupLocation(normalizedPickupLocation);
        item.setTitle(nextTitle);
        item.setDescription(normalizedDesc);
        item.setPrice(cmd.price());
        item.setOriginalPrice(cmd.originalPrice());
        item.setItemCondition(resolvedCondition);
        item.setStock(resolvedStock);
        item.setCoverImageKey(nextCoverImageKey);
        item.setUpdatedAt(now);

        cacheEvictor.evictItemAfterCommit(itemId);
        return toDetailData(item, newKeys);
    }

    @Transactional(rollbackFor = Exception.class)
    public void offShelf(Long sellerId, Long itemId) {
        ItemEntity item = requireOwnedItem(sellerId, itemId);
        if (item.getStatus() == ItemStatus.OFF_SHELF) {
            return;
        }
        if (item.getStatus() == ItemStatus.SOLD || item.getStatus() == ItemStatus.REMOVED) {
            throw new BusinessException(ErrorCode.CONFLICT, "Item cannot be taken off shelf in current state");
        }
        LocalDateTime now = LocalDateTime.now(AuthService.APP_ZONE);
        ItemEntity patch = new ItemEntity();
        patch.setId(itemId);
        patch.setVersion(item.getVersion());
        patch.setStatus(ItemStatus.OFF_SHELF);
        patch.setOriginalPrice(item.getOriginalPrice());
        patch.setUpdatedAt(now);

        requireOptimisticUpdate(patch);
        item.setStatus(ItemStatus.OFF_SHELF);
        cacheEvictor.evictItemAfterCommit(itemId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void onShelf(Long sellerId, Long itemId) {
        ItemEntity item = requireOwnedItem(sellerId, itemId);
        if (item.getStatus() == ItemStatus.ON_SALE) {
            return;
        }
        if (item.getStatus() != ItemStatus.OFF_SHELF) {
            throw new BusinessException(ErrorCode.CONFLICT, "Only off-shelf items can be relisted");
        }
        if (item.getStock() == null || item.getStock() <= 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Cannot relist item with zero available stock");
        }
        LocalDateTime now = LocalDateTime.now(AuthService.APP_ZONE);
        ItemEntity patch = new ItemEntity();
        patch.setId(itemId);
        patch.setVersion(item.getVersion());
        patch.setStatus(ItemStatus.ON_SALE);
        patch.setOriginalPrice(item.getOriginalPrice());
        patch.setUpdatedAt(now);

        requireOptimisticUpdate(patch);
        item.setStatus(ItemStatus.ON_SALE);
        cacheEvictor.evictItemAfterCommit(itemId);
    }

    public PageResult<ItemSummaryData> listMyItems(Long sellerId, ItemStatus status, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));

        LambdaQueryWrapper<ItemEntity> wrapper = new LambdaQueryWrapper<ItemEntity>()
                .eq(ItemEntity::getSellerId, sellerId)
                .eq(status != null, ItemEntity::getStatus, status)
                .orderByDesc(ItemEntity::getCreatedAt, ItemEntity::getId);

        Page<ItemEntity> result = itemMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<ItemSummaryData> records = result.getRecords().stream()
                .map(this::toSummaryData)
                .toList();
        return new PageResult<>(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    private void requireOptimisticUpdate(ItemEntity patch) {
        int affected = itemMapper.updateById(patch);
        if (affected != 1) {
            throw new BusinessException(ErrorCode.CONFLICT, "Item was modified concurrently, please retry");
        }
    }

    private ItemEntity requireOwnedItem(Long sellerId, Long itemId) {
        ItemEntity item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Item not found");
        }
        if (!sellerId.equals(item.getSellerId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "You do not have permission to modify this item");
        }
        return item;
    }

    private void validateCommonFields(
            String title,
            String description,
            String pickupLocation,
            Long categoryId,
            BigDecimal price,
            BigDecimal originalPrice,
            Integer stock,
            List<String> imageKeys
    ) {
        if (title == null || title.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Title is required");
        }
        if (categoryId == null || categoryId <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Category is required");
        }
        if (pickupLocation != null && pickupLocation.length() > MAX_PICKUP_LOCATION_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "面交地点长度不能超过 100 字");
        }
        if (sensitiveWordFilter.containsSensitiveWord(title)
                || (description != null && !description.isEmpty() && sensitiveWordFilter.containsSensitiveWord(description))
                || (pickupLocation != null && sensitiveWordFilter.containsSensitiveWord(pickupLocation))) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Item title, description or pickup location contains prohibited content");
        }
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Price must be greater than zero");
        }
        if (originalPrice != null && originalPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Original price must be positive");
        }
        if (stock == null || stock < 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Stock must be at least 1");
        }
        if (imageKeys != null && imageKeys.size() > MAX_IMAGES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Item can include at most 9 images");
        }
    }

    private void saveImages(Long itemId, List<String> keys, LocalDateTime now) {
        for (int i = 0; i < keys.size(); i++) {
            ItemImageEntity img = new ItemImageEntity();
            img.setItemId(itemId);
            img.setObjectKey(keys.get(i));
            img.setSortOrder(i);
            img.setCreatedAt(now);
            itemImageMapper.insert(img);
        }
    }

    private boolean sameNullableDecimal(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.compareTo(b) == 0;
    }

    private String normalizeNullableTrim(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ItemSummaryData toSummaryData(ItemEntity e) {
        String coverUrl = (e.getCoverImageKey() != null && !e.getCoverImageKey().isBlank())
                ? storageService.buildPublicUrl(e.getCoverImageKey())
                : null;
        return new ItemSummaryData(
                e.getId(), e.getSellerId(), e.getCategoryId(), e.getCollegeId(), e.getPickupPointId(), e.getPickupLocation(),
                e.getTitle(), e.getPrice(), e.getOriginalPrice(), e.getItemCondition(), e.getStatus(),
                e.getStock(), e.getLockedStock(), e.getViewCount(), coverUrl, e.getCreatedAt()
        );
    }

    private ItemDetailData toDetailData(ItemEntity e, List<String> imageKeys) {
        List<String> urls = imageKeys.stream().map(storageService::buildPublicUrl).toList();
        return new ItemDetailData(
                e.getId(), e.getSellerId(), null, null,
                e.getCategoryId(), e.getCollegeId(), e.getPickupPointId(), e.getPickupLocation(),
                e.getTitle(), e.getDescription(), e.getPrice(), e.getOriginalPrice(),
                e.getItemCondition(), e.getStatus(), e.getStock(), e.getLockedStock(),
                e.getViewCount(), imageKeys, urls, e.getCreatedAt(), e.getUpdatedAt()
        );
    }

    public record CreateItemCommand(
            String title,
            String description,
            BigDecimal price,
            BigDecimal originalPrice,
            ItemCondition itemCondition,
            Long categoryId,
            Long collegeId,
            Long pickupPointId,
            String pickupLocation,
            Integer stock,
            List<String> imageKeys,
            String turnstileToken
    ) { }

    public record UpdateItemCommand(
            String title,
            String description,
            BigDecimal price,
            BigDecimal originalPrice,
            ItemCondition itemCondition,
            Long categoryId,
            Long collegeId,
            Long pickupPointId,
            String pickupLocation,
            Integer stock,
            List<String> imageKeys
    ) { }
}
