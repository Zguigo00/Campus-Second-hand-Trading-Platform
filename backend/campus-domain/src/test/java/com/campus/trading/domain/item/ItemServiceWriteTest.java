package com.campus.trading.domain.item;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.auth.TurnstileVerifier;
import com.campus.trading.domain.media.MediaUploadService;
import com.campus.trading.domain.storage.StorageBucketType;
import com.campus.trading.domain.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemServiceWriteTest {

    @Mock
    private ItemMapper itemMapper;

    @Mock
    private ItemImageMapper itemImageMapper;

    @Mock
    private MediaUploadService mediaUploadService;

    @Mock
    private TurnstileVerifier turnstileVerifier;

    @Mock
    private StorageService storageService;

    @Mock
    private ItemCacheEvictor cacheEvictor;

    private DfaSensitiveWordFilter sensitiveWordFilter;
    private ItemService itemService;

    @BeforeEach
    void setUp() {
        sensitiveWordFilter = new DfaSensitiveWordFilter(List.of("刷单", "代考"));
        lenient().when(storageService.buildPublicUrl(any())).thenAnswer(inv -> "https://img.example.com/" + inv.getArgument(0));
        lenient().when(itemMapper.updateById(any(ItemEntity.class))).thenReturn(1);
        lenient().when(itemMapper.updateEditableFields(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        )).thenReturn(1);
        itemService = new ItemService(
                itemMapper,
                itemImageMapper,
                mediaUploadService,
                sensitiveWordFilter,
                storageService,
                cacheEvictor
        );
    }

    @Test
    void createItemRejectsSensitiveWordsBeforePersisting() {
        ItemService.CreateItemCommand cmd = new ItemService.CreateItemCommand(
                "高薪校园刷单兼职教材",
                "描述正常",
                new BigDecimal("25.00"),
                null,
                ItemCondition.GOOD,
                1L, 1L, 1L, null, 1,
                List.of("items/10/202612/a.jpg"),
                "tok"
        );

        assertThatThrownBy(() -> itemService.createItem(10L, cmd))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        ItemService.CreateItemCommand badPickup = new ItemService.CreateItemCommand(
                "正常教材",
                "描述正常",
                new BigDecimal("25.00"),
                null,
                ItemCondition.GOOD,
                1L, null, null, "三食堂门口代考交易", 1,
                List.of(),
                "tok"
        );
        assertThatThrownBy(() -> itemService.createItem(10L, badPickup))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        verify(itemMapper, never()).insert(any(ItemEntity.class));
    }

    @Test
    void createItemValidatesTurnstileBindsMediaSavesImagesAndEvictsCache() {
        doAnswer(inv -> {
            ItemEntity e = inv.getArgument(0);
            e.setId(501L);
            return 1;
        }).when(itemMapper).insert(any(ItemEntity.class));

        ItemService.CreateItemCommand cmd = new ItemService.CreateItemCommand(
                "高等数学同济第七版",
                "九成新无笔记，图书馆南门自提",
                new BigDecimal("28.50"),
                new BigDecimal("58.00"),
                ItemCondition.LIKE_NEW,
                1L, null, null, "  图书馆南门台阶  ", 2,
                List.of("items/10/202612/cover.jpg", "items/10/202612/inner.jpg"),
                "turnstile-tok"
        );

        ItemDetailData created = itemService.createItem(10L, cmd);

        verify(mediaUploadService).validateAndBindKeys(
                10L, StorageBucketType.PUBLIC_ITEMS, List.of("items/10/202612/cover.jpg", "items/10/202612/inner.jpg")
        );

        ArgumentCaptor<ItemEntity> captor = ArgumentCaptor.forClass(ItemEntity.class);
        verify(itemMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(ItemStatus.ON_SALE);
        assertThat(captor.getValue().getLockedStock()).isZero();
        assertThat(captor.getValue().getPickupLocation()).isEqualTo("图书馆南门台阶");
        assertThat(captor.getValue().getCoverImageKey()).isEqualTo("items/10/202612/cover.jpg");
        verify(itemImageMapper, times(2)).insert(any(ItemImageEntity.class));
        verify(cacheEvictor).evictItemAfterCommit(501L);

        assertThat(created.id()).isEqualTo(501L);
        assertThat(created.pickupLocation()).isEqualTo("图书馆南门台阶");
        assertThat(created.imageUrls()).containsExactly(
                "https://img.example.com/items/10/202612/cover.jpg",
                "https://img.example.com/items/10/202612/inner.jpg"
        );
    }

    @Test
    void createItemAllowsMinimalFieldsWithDefaultsAndNoImages() {
        doAnswer(inv -> {
            ItemEntity e = inv.getArgument(0);
            e.setId(502L);
            return 1;
        }).when(itemMapper).insert(any(ItemEntity.class));

        ItemService.CreateItemCommand cmd = new ItemService.CreateItemCommand(
                "小米台灯",
                null,
                new BigDecimal("35.00"),
                null,
                null,
                2L,
                null,
                null,
                "   ",
                null,
                null,
                "turnstile-tok"
        );

        ItemDetailData created = itemService.createItem(10L, cmd);

        ArgumentCaptor<ItemEntity> captor = ArgumentCaptor.forClass(ItemEntity.class);
        verify(itemMapper).insert(captor.capture());
        assertThat(captor.getValue().getDescription()).isEmpty();
        assertThat(captor.getValue().getItemCondition()).isEqualTo(ItemCondition.LIKE_NEW);
        assertThat(captor.getValue().getStock()).isEqualTo(1);
        assertThat(captor.getValue().getCollegeId()).isNull();
        assertThat(captor.getValue().getPickupPointId()).isNull();
        assertThat(captor.getValue().getPickupLocation()).isNull();
        assertThat(captor.getValue().getCoverImageKey()).isNull();
        verify(itemImageMapper, never()).insert(any(ItemImageEntity.class));
        assertThat(created.id()).isEqualTo(502L);
        assertThat(created.imageKeys()).isEmpty();
        assertThat(created.imageUrls()).isEmpty();
        assertThat(created.collegeId()).isNull();
        assertThat(created.pickupPointId()).isNull();
        assertThat(created.pickupLocation()).isNull();
    }

    @Test
    void updateItemRejectsNonOwnerWithForbidden() {
        ItemEntity existing = sampleItem(601L, 10L, ItemStatus.ON_SALE, 1, 0);
        when(itemMapper.selectById(601L)).thenReturn(existing);

        ItemService.UpdateItemCommand cmd = new ItemService.UpdateItemCommand(
                "新标题", "新描述", new BigDecimal("30.00"), null,
                ItemCondition.GOOD, 1L, 1L, 1L, "南门", 1, List.of("items/99/202612/x.jpg")
        );

        assertThatThrownBy(() -> itemService.updateItem(99L, 601L, cmd))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void updateItemWithLockedStockForbidsCoreFieldChangesAndStockDecreaseButAllowsStockIncrease() {
        ItemEntity partiallyLocked = sampleItem(701L, 10L, ItemStatus.ON_SALE, 1, 2);
        when(itemMapper.selectById(701L)).thenReturn(partiallyLocked);
        when(itemImageMapper.selectList(any())).thenReturn(List.of(sampleImage(701L, "items/10/202612/1.jpg", 0)));

        // Changing price while locked_stock > 0 -> CONFLICT
        ItemService.UpdateItemCommand priceChange = new ItemService.UpdateItemCommand(
                partiallyLocked.getTitle(), partiallyLocked.getDescription(), new BigDecimal("99.00"), partiallyLocked.getOriginalPrice(),
                partiallyLocked.getItemCondition(), partiallyLocked.getCategoryId(), partiallyLocked.getCollegeId(),
                partiallyLocked.getPickupPointId(), partiallyLocked.getPickupLocation(), 1, List.of("items/10/202612/1.jpg")
        );
        assertThatThrownBy(() -> itemService.updateItem(10L, 701L, priceChange))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);

        // Changing custom pickupLocation while locked_stock > 0 -> CONFLICT
        ItemService.UpdateItemCommand pickupChange = new ItemService.UpdateItemCommand(
                partiallyLocked.getTitle(), partiallyLocked.getDescription(), partiallyLocked.getPrice(), partiallyLocked.getOriginalPrice(),
                partiallyLocked.getItemCondition(), partiallyLocked.getCategoryId(), null,
                null, "改为西区大门", 1, List.of("items/10/202612/1.jpg")
        );
        assertThatThrownBy(() -> itemService.updateItem(10L, 701L, pickupChange))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);

        // Decreasing stock while locked_stock > 0 -> CONFLICT
        ItemService.UpdateItemCommand decreaseStock = new ItemService.UpdateItemCommand(
                partiallyLocked.getTitle(), partiallyLocked.getDescription(), partiallyLocked.getPrice(), partiallyLocked.getOriginalPrice(),
                partiallyLocked.getItemCondition(), partiallyLocked.getCategoryId(), null,
                null, partiallyLocked.getPickupLocation(), 0, List.of("items/10/202612/1.jpg")
        );
        assertThatThrownBy(() -> itemService.updateItem(10L, 701L, decreaseStock))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);

        // Increasing remaining stock without sending legacy collegeId/pickupPointId while keeping pickupLocation unchanged -> ALLOWED
        ItemService.UpdateItemCommand increaseStock = new ItemService.UpdateItemCommand(
                partiallyLocked.getTitle(), partiallyLocked.getDescription(), partiallyLocked.getPrice(), partiallyLocked.getOriginalPrice(),
                partiallyLocked.getItemCondition(), partiallyLocked.getCategoryId(), null,
                null, partiallyLocked.getPickupLocation(), 4, List.of("items/10/202612/1.jpg")
        );
        ItemDetailData updated = itemService.updateItem(10L, 701L, increaseStock);
        assertThat(updated.stock()).isEqualTo(4);
        verify(itemMapper).updateById(any(ItemEntity.class));
        verify(cacheEvictor).evictItemAfterCommit(701L);
    }

    @Test
    void offShelfAllowedWhilePartiallyLockedAndOnShelfRejectsRemovedOrSoldOrZeroStock() {
        ItemEntity partiallyLocked = sampleItem(801L, 10L, ItemStatus.ON_SALE, 1, 1);
        when(itemMapper.selectById(801L)).thenReturn(partiallyLocked);

        itemService.offShelf(10L, 801L);
        assertThat(partiallyLocked.getStatus()).isEqualTo(ItemStatus.OFF_SHELF);
        verify(cacheEvictor).evictItemAfterCommit(801L);

        ItemEntity removed = sampleItem(802L, 10L, ItemStatus.REMOVED, 1, 0);
        when(itemMapper.selectById(802L)).thenReturn(removed);
        assertThatThrownBy(() -> itemService.onShelf(10L, 802L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);

        ItemEntity zeroStock = sampleItem(803L, 10L, ItemStatus.OFF_SHELF, 0, 1);
        when(itemMapper.selectById(803L)).thenReturn(zeroStock);
        assertThatThrownBy(() -> itemService.onShelf(10L, 803L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void optimisticLockConflictThrowsConflictAndDoesNotMutateImages() {
        ItemEntity existing = sampleItem(901L, 10L, ItemStatus.ON_SALE, 1, 0);
        when(itemMapper.selectById(901L)).thenReturn(existing);
        when(itemImageMapper.selectList(any())).thenReturn(List.of(sampleImage(901L, "items/10/202612/old.jpg", 0)));
        when(itemMapper.updateEditableFields(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
        )).thenReturn(0);

        ItemService.UpdateItemCommand cmd = new ItemService.UpdateItemCommand(
                "修改标题", "修改描述信息", new BigDecimal("50.00"), null,
                ItemCondition.GOOD, 1L, 1L, 1L, "图书馆南门", 1, List.of("items/10/202612/new.jpg")
        );

        assertThatThrownBy(() -> itemService.updateItem(10L, 901L, cmd))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);

        verify(itemImageMapper, never()).delete(any());
        verify(itemImageMapper, never()).insert(any(ItemImageEntity.class));
        verify(cacheEvictor, never()).evictItemAfterCommit(901L);
    }

    @Test
    void nonOwnerCannotOffShelfOrOnShelfItem() {
        ItemEntity existing = sampleItem(902L, 10L, ItemStatus.ON_SALE, 1, 0);
        when(itemMapper.selectById(902L)).thenReturn(existing);

        assertThatThrownBy(() -> itemService.offShelf(99L, 902L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> itemService.onShelf(99L, 902L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void updateItemClearsOptionalFieldsAndImagesWithoutTouchingViewCount() {
        ItemEntity existing = sampleItem(903L, 10L, ItemStatus.ON_SALE, 2, 0);
        existing.setViewCount(42L);
        when(itemMapper.selectById(903L)).thenReturn(existing);
        when(itemImageMapper.selectList(any())).thenReturn(List.of(sampleImage(903L, "items/10/202612/1.jpg", 0)));

        ItemService.UpdateItemCommand cmd = new ItemService.UpdateItemCommand(
                "更新标题", "", new BigDecimal("21.00"), null,
                ItemCondition.LIKE_NEW, 1L, null, null, "  ", 2, List.of()
        );

        ItemDetailData updated = itemService.updateItem(10L, 903L, cmd);

        verify(itemMapper).updateEditableFields(
                eq(903L), eq(1L), isNull(), isNull(), isNull(),
                eq("更新标题"), eq(""), eq(new BigDecimal("21.00")), isNull(),
                eq(ItemCondition.LIKE_NEW), eq(2), isNull(), any(), eq(0)
        );
        verify(itemMapper, never()).updateById(any(ItemEntity.class));
        verify(itemImageMapper).delete(any());
        verify(itemImageMapper, never()).insert(any(ItemImageEntity.class));
        assertThat(updated.viewCount()).isEqualTo(42L);
        assertThat(updated.collegeId()).isNull();
        assertThat(updated.pickupPointId()).isNull();
        assertThat(updated.pickupLocation()).isNull();
        assertThat(updated.imageKeys()).isEmpty();
    }

    private ItemEntity sampleItem(Long id, Long sellerId, ItemStatus status, int stock, int lockedStock) {
        ItemEntity e = new ItemEntity();
        e.setId(id);
        e.setSellerId(sellerId);
        e.setCategoryId(1L);
        e.setCollegeId(1L);
        e.setPickupPointId(1L);
        e.setPickupLocation("图书馆南门");
        e.setTitle("线性代数教材");
        e.setDescription("九五新，附习题册");
        e.setPrice(new BigDecimal("20.00"));
        e.setOriginalPrice(new BigDecimal("45.00"));
        e.setItemCondition(ItemCondition.LIKE_NEW);
        e.setStatus(status);
        e.setStock(stock);
        e.setLockedStock(lockedStock);
        e.setViewCount(0L);
        e.setCoverImageKey("items/10/202612/1.jpg");
        e.setVersion(0);
        return e;
    }

    private ItemImageEntity sampleImage(Long itemId, String key, int order) {
        ItemImageEntity img = new ItemImageEntity();
        img.setItemId(itemId);
        img.setObjectKey(key);
        img.setSortOrder(order);
        return img;
    }
}
