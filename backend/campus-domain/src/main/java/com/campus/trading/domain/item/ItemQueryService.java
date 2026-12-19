package com.campus.trading.domain.item;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ItemQueryService {

    private final ItemMapper itemMapper;
    private final ItemImageMapper itemImageMapper;
    private final UserMapper userMapper;
    private final ItemCacheService itemCacheService;
    private final StorageService storageService;

    public ItemQueryService(
            ItemMapper itemMapper,
            ItemImageMapper itemImageMapper,
            UserMapper userMapper,
            ItemCacheService itemCacheService,
            StorageService storageService
    ) {
        this.itemMapper = itemMapper;
        this.itemImageMapper = itemImageMapper;
        this.userMapper = userMapper;
        this.itemCacheService = itemCacheService;
        this.storageService = storageService;
    }

    public ItemDetailData getItemDetail(Long itemId, Long viewerUserId, boolean viewerIsAdmin) {
        ItemCacheSnapshot snapshot = itemCacheService.getOrLoad(itemId, () -> loadSnapshotFromDb(itemId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Item not found"));

        boolean isOwner = viewerUserId != null && viewerUserId.equals(snapshot.sellerId());
        boolean isPublicStatus = snapshot.status() == ItemStatus.ON_SALE
                || snapshot.status() == ItemStatus.LOCKED
                || snapshot.status() == ItemStatus.SOLD;

        if (!isPublicStatus && !isOwner && !viewerIsAdmin) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Item not found");
        }

        if (snapshot.status() == ItemStatus.ON_SALE && !isOwner) {
            itemCacheService.recordView(itemId);
        }

        List<String> keys = snapshot.imageKeys() != null ? snapshot.imageKeys() : List.of();
        List<String> urls = keys.stream().map(storageService::buildPublicUrl).toList();

        return new ItemDetailData(
                snapshot.id(),
                snapshot.sellerId(),
                snapshot.sellerNickname(),
                snapshot.sellerCreditScore(),
                snapshot.categoryId(),
                snapshot.collegeId(),
                snapshot.pickupPointId(),
                snapshot.pickupLocation(),
                snapshot.title(),
                snapshot.description(),
                snapshot.price(),
                snapshot.originalPrice(),
                snapshot.itemCondition(),
                snapshot.status(),
                snapshot.stock(),
                snapshot.lockedStock(),
                snapshot.viewCount(),
                keys,
                urls,
                snapshot.createdAt(),
                snapshot.updatedAt()
        );
    }

    public PageResult<ItemSummaryData> searchItems(ItemSearchQuery query) {
        int safePage = Math.max(1, query.page());
        int safeSize = Math.min(50, Math.max(1, query.size()));

        LambdaQueryWrapper<ItemEntity> wrapper = new LambdaQueryWrapper<ItemEntity>()
                .eq(ItemEntity::getStatus, ItemStatus.ON_SALE)
                .eq(query.categoryId() != null, ItemEntity::getCategoryId, query.categoryId())
                .eq(query.collegeId() != null, ItemEntity::getCollegeId, query.collegeId())
                .eq(query.pickupPointId() != null, ItemEntity::getPickupPointId, query.pickupPointId())
                .eq(query.condition() != null, ItemEntity::getItemCondition, query.condition())
                .ge(query.minPrice() != null, ItemEntity::getPrice, query.minPrice())
                .le(query.maxPrice() != null, ItemEntity::getPrice, query.maxPrice());

        if (query.keyword() != null && !query.keyword().isBlank()) {
            String trimmed = query.keyword().trim();
            String sanitizedForFulltext = trimmed.replaceAll("[+\\-><()~*\"@]+", " ").trim();
            if (sanitizedForFulltext.length() >= 2) {
                wrapper.apply("MATCH(title, description) AGAINST({0} IN BOOLEAN MODE)", sanitizedForFulltext);
            } else {
                wrapper.and(w -> w.like(ItemEntity::getTitle, trimmed).or().like(ItemEntity::getDescription, trimmed));
            }
        }

        ItemSearchQuery.SortBy sort = query.sortBy() != null ? query.sortBy() : ItemSearchQuery.SortBy.LATEST;
        switch (sort) {
            case PRICE_ASC -> wrapper.orderByAsc(ItemEntity::getPrice, ItemEntity::getId);
            case PRICE_DESC -> wrapper.orderByDesc(ItemEntity::getPrice, ItemEntity::getId);
            case HOT -> wrapper.orderByDesc(ItemEntity::getViewCount, ItemEntity::getCreatedAt);
            case LATEST -> wrapper.orderByDesc(ItemEntity::getCreatedAt, ItemEntity::getId);
        }

        Page<ItemEntity> page = itemMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<ItemSummaryData> records = page.getRecords().stream()
                .map(this::toSummaryData)
                .toList();
        return new PageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize());
    }

    public List<ItemSummaryData> listHotItems(int limit) {
        int safeLimit = Math.min(20, Math.max(1, limit));
        List<Long> hotIds = itemCacheService.getHotItemIds(safeLimit * 2);

        if (!hotIds.isEmpty()) {
            List<ItemEntity> found = itemMapper.selectList(new LambdaQueryWrapper<ItemEntity>()
                    .in(ItemEntity::getId, hotIds)
                    .eq(ItemEntity::getStatus, ItemStatus.ON_SALE));
            Map<Long, ItemEntity> byId = found.stream()
                    .collect(Collectors.toMap(ItemEntity::getId, Function.identity(), (a, b) -> a));

            List<ItemSummaryData> ordered = new ArrayList<>();
            for (Long id : hotIds) {
                ItemEntity entity = byId.get(id);
                if (entity != null) {
                    ordered.add(toSummaryData(entity));
                    if (ordered.size() >= safeLimit) {
                        return ordered;
                    }
                } else {
                    itemCacheService.removeFromHot(id);
                }
            }
            if (!ordered.isEmpty()) {
                return ordered;
            }
        }

        List<ItemEntity> fallback = itemMapper.selectList(new LambdaQueryWrapper<ItemEntity>()
                .eq(ItemEntity::getStatus, ItemStatus.ON_SALE)
                .orderByDesc(ItemEntity::getViewCount, ItemEntity::getCreatedAt)
                .last("LIMIT " + safeLimit));
        return fallback.stream().map(this::toSummaryData).toList();
    }

    private Optional<ItemCacheSnapshot> loadSnapshotFromDb(Long itemId) {
        ItemEntity item = itemMapper.selectById(itemId);
        if (item == null) {
            return Optional.empty();
        }
        UserEntity seller = userMapper.selectById(item.getSellerId());
        List<String> keys = itemImageMapper.selectList(new LambdaQueryWrapper<ItemImageEntity>()
                        .eq(ItemImageEntity::getItemId, itemId)
                        .orderByAsc(ItemImageEntity::getSortOrder, ItemImageEntity::getId))
                .stream()
                .map(ItemImageEntity::getObjectKey)
                .toList();

        return Optional.of(new ItemCacheSnapshot(
                item.getId(),
                item.getSellerId(),
                seller != null ? seller.getNickname() : "校内同学",
                seller != null ? seller.getCreditScore() : 100,
                item.getCategoryId(),
                item.getCollegeId(),
                item.getPickupPointId(),
                item.getPickupLocation(),
                item.getTitle(),
                item.getDescription(),
                item.getPrice(),
                item.getOriginalPrice(),
                item.getItemCondition(),
                item.getStatus(),
                item.getStock(),
                item.getLockedStock(),
                item.getViewCount(),
                keys,
                item.getCreatedAt(),
                item.getUpdatedAt()
        ));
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
}
