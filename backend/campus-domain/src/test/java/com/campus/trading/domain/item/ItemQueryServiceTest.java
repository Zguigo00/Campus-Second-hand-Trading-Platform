package com.campus.trading.domain.item;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemQueryServiceTest {

    @Mock
    private ItemMapper itemMapper;

    @Mock
    private ItemImageMapper itemImageMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private ItemCacheService itemCacheService;

    @Mock
    private StorageService storageService;

    private ItemQueryService queryService;

    @BeforeEach
    void setUp() {
        lenient().when(storageService.buildPublicUrl(any())).thenAnswer(inv -> "https://img.example.com/" + inv.getArgument(0));
        queryService = new ItemQueryService(itemMapper, itemImageMapper, userMapper, itemCacheService, storageService);
    }

    @Test
    void offShelfItemIsHiddenFromAnonymousAndOtherUsersButVisibleToSellerAndAdmin() {
        ItemCacheSnapshot offShelf = new ItemCacheSnapshot(
                201L, 10L, "卖家甲", 102,
                1L, 1L, 1L, "图书馆南门",
                "已下架耳机", "描述", new BigDecimal("88.00"), null,
                ItemCondition.GOOD, ItemStatus.OFF_SHELF, 1, 0, 10L,
                List.of("items/10/202612/p.jpg"), LocalDateTime.now(), LocalDateTime.now()
        );
        when(itemCacheService.getOrLoad(eq(201L), any())).thenReturn(Optional.of(offShelf));

        // Anonymous visitor -> 404
        assertThatThrownBy(() -> queryService.getItemDetail(201L, null, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);

        // Other student -> 404
        assertThatThrownBy(() -> queryService.getItemDetail(201L, 99L, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);

        // Seller -> visible, does not inflate public hot views
        ItemDetailData forSeller = queryService.getItemDetail(201L, 10L, false);
        assertThat(forSeller.id()).isEqualTo(201L);
        verify(itemCacheService, never()).recordView(201L);

        // Admin -> visible
        ItemDetailData forAdmin = queryService.getItemDetail(201L, 1L, true);
        assertThat(forAdmin.id()).isEqualTo(201L);

        // REMOVED item -> hidden from non-owner, visible to admin
        ItemCacheSnapshot removed = new ItemCacheSnapshot(
                203L, 10L, "卖家甲", 102,
                1L, 1L, 1L, "图书馆南门",
                "违规下架商品", "描述", new BigDecimal("50.00"), null,
                ItemCondition.GOOD, ItemStatus.REMOVED, 1, 0, 5L,
                List.of("items/10/202612/r.jpg"), LocalDateTime.now(), LocalDateTime.now()
        );
        when(itemCacheService.getOrLoad(eq(203L), any())).thenReturn(Optional.of(removed));
        assertThatThrownBy(() -> queryService.getItemDetail(203L, 99L, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(queryService.getItemDetail(203L, 1L, true).status()).isEqualTo(ItemStatus.REMOVED);
    }

    @Test
    void publicOnSaleItemDetailRecordsViewAndBuildsPublicUrls() {
        ItemCacheSnapshot onSale = new ItemCacheSnapshot(
                202L, 10L, "卖家甲", 105,
                1L, null, null, "东区一食堂门口",
                "二手显示器", "无坏点", new BigDecimal("350.00"), new BigDecimal("799.00"),
                ItemCondition.LIKE_NEW, ItemStatus.ON_SALE, 1, 0, 20L,
                List.of("items/10/202612/m1.jpg"), LocalDateTime.now(), LocalDateTime.now()
        );
        when(itemCacheService.getOrLoad(eq(202L), any())).thenReturn(Optional.of(onSale));

        ItemDetailData detail = queryService.getItemDetail(202L, null, false);

        assertThat(detail.title()).isEqualTo("二手显示器");
        assertThat(detail.pickupLocation()).isEqualTo("东区一食堂门口");
        assertThat(detail.imageUrls()).containsExactly("https://img.example.com/items/10/202612/m1.jpg");
        verify(itemCacheService).recordView(202L);
    }

    @Test
    void listHotItemsFallsBackToDatabaseWhenRedisHotZSetEmpty() {
        when(itemCacheService.getHotItemIds(anyInt())).thenReturn(List.of());
        ItemEntity e = new ItemEntity();
        e.setId(301L);
        e.setSellerId(10L);
        e.setTitle("热门高数真题");
        e.setPrice(new BigDecimal("15.00"));
        e.setItemCondition(ItemCondition.GOOD);
        e.setStatus(ItemStatus.ON_SALE);
        e.setStock(1);
        e.setLockedStock(0);
        e.setViewCount(99L);
        e.setCoverImageKey("items/10/202612/hot.jpg");
        when(itemMapper.selectList(any())).thenReturn(List.of(e));

        List<ItemSummaryData> hot = queryService.listHotItems(6);

        assertThat(hot).hasSize(1);
        assertThat(hot.get(0).id()).isEqualTo(301L);
        assertThat(hot.get(0).coverImageUrl()).isEqualTo("https://img.example.com/items/10/202612/hot.jpg");
    }
}
