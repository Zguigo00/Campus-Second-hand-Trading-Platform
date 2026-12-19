package com.campus.trading.domain.governance;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.domain.auth.AuthService;
import com.campus.trading.domain.item.ItemCacheEvictor;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminModerationServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private ItemMapper itemMapper;
    @Mock
    private OrderMapper orderMapper;
    @Mock
    private AuthService authService;
    @Mock
    private ItemCacheEvictor itemCacheEvictor;
    @Mock
    private NotificationService notificationService;

    private AdminModerationService moderationService;

    @BeforeEach
    void setUp() {
        moderationService = new AdminModerationService(
                userMapper, itemMapper, orderMapper, authService, itemCacheEvictor, notificationService
        );
    }

    @Test
    void banUserForbidsBanningSelfOrAnotherAdmin() {
        UserEntity otherAdmin = user(2L, UserRole.ADMIN, UserStatus.ACTIVE);
        when(userMapper.selectById(2L)).thenReturn(otherAdmin);

        assertThatThrownBy(() -> moderationService.banUser(1L, 1L, "self"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> moderationService.banUser(1L, 2L, "admin"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        verify(authService, never()).markUserBanned(anyLong());
    }

    @Test
    void banUserCascadesSessionRevocationOffShelvesItemsBeforeReleasingOrderStockAndNotifiesCounterparties() {
        UserEntity badStudent = user(20L, UserRole.STUDENT, UserStatus.ACTIVE);
        when(userMapper.selectById(20L)).thenReturn(badStudent);

        ItemEntity ownOnSale = item(101L, 20L, ItemStatus.ON_SALE);
        ItemEntity ownLocked = item(102L, 20L, ItemStatus.LOCKED);
        when(itemMapper.selectList(any())).thenReturn(List.of(ownOnSale, ownLocked));
        when(itemMapper.offShelfActiveItemsBySeller(20L)).thenReturn(2);

        OrderEntity asSellerOrder = activeOrder(501L, 102L, 30L, 20L, 1);
        OrderEntity asBuyerOrder = activeOrder(502L, 205L, 20L, 40L, 2);
        when(orderMapper.selectList(any())).thenReturn(List.of(asSellerOrder, asBuyerOrder));
        when(orderMapper.forceCancelActiveOrder(eq(501L), anyString(), any())).thenReturn(1);
        when(orderMapper.forceCancelActiveOrder(eq(502L), anyString(), any())).thenReturn(1);
        when(itemMapper.releaseLockedStock(102L, 1)).thenReturn(1);
        when(itemMapper.releaseLockedStock(205L, 2)).thenReturn(1);

        BanCascadeResult result = moderationService.banUser(1L, 20L, "发布违规广告");

        assertThat(result.userId()).isEqualTo(20L);
        assertThat(result.offShelvedItems()).isEqualTo(2);
        assertThat(result.cancelledOrders()).isEqualTo(2);

        // Critical invariant: seller's active items MUST be off-shelved BEFORE releasing locked stock
        InOrder order = inOrder(authService, itemMapper, orderMapper);
        order.verify(authService).markUserBanned(20L);
        order.verify(itemMapper).offShelfActiveItemsBySeller(20L);
        order.verify(orderMapper).forceCancelActiveOrder(eq(501L), anyString(), any());
        order.verify(itemMapper).releaseLockedStock(102L, 1);

        verify(itemCacheEvictor).evictItemAfterCommit(101L);
        verify(itemCacheEvictor).evictItemAfterCommit(102L);
        verify(itemCacheEvictor).evictItemAfterCommit(205L);
        verify(notificationService).notifyUser(eq(30L), eq(NotificationType.ORDER_CANCELLED), anyString(), anyString(), eq("ORDER"), eq(501L));
        verify(notificationService).notifyUser(eq(40L), eq(NotificationType.ORDER_CANCELLED), anyString(), anyString(), eq("ORDER"), eq(502L));
    }

    @Test
    void unbanUserRestoresLoginOnlyWithoutReListingItemsOrOrders() {
        UserEntity banned = user(20L, UserRole.STUDENT, UserStatus.BANNED);
        when(userMapper.selectById(20L)).thenReturn(banned);

        moderationService.unbanUser(1L, 20L);

        verify(authService).markUserUnbanned(20L);
        verify(itemMapper, never()).updateById(any(ItemEntity.class));
        verify(orderMapper, never()).updateById(any(OrderEntity.class));
    }

    @Test
    void forceRemoveItemCancelsActiveOrdersAndNotifiesSellerAndBuyers() {
        ItemEntity item = item(105L, 10L, ItemStatus.ON_SALE);
        when(itemMapper.selectById(105L)).thenReturn(item);
        when(itemMapper.forceRemoveItem(105L)).thenReturn(1);

        OrderEntity active = activeOrder(601L, 105L, 20L, 10L, 1);
        when(orderMapper.selectList(any())).thenReturn(List.of(active));
        when(orderMapper.forceCancelActiveOrder(eq(601L), anyString(), any())).thenReturn(1);
        when(itemMapper.releaseLockedStock(105L, 1)).thenReturn(1);

        int cancelled = moderationService.forceRemoveItem(1L, 105L, "疑似违禁品");

        assertThat(cancelled).isEqualTo(1);
        verify(itemMapper).forceRemoveItem(105L);
        verify(itemCacheEvictor).evictItemAfterCommit(105L);
        verify(notificationService).notifyUser(eq(10L), eq(NotificationType.SYSTEM), anyString(), anyString(), eq("ITEM"), eq(105L));
        verify(notificationService).notifyUser(eq(20L), eq(NotificationType.ORDER_CANCELLED), anyString(), anyString(), eq("ORDER"), eq(601L));
    }

    @Test
    void forceCancelOrderWithFaultDeductsThreeCreditPointsFromFaultyParticipant() {
        OrderEntity order = activeOrder(701L, 105L, 20L, 10L, 1);
        when(orderMapper.selectById(701L)).thenReturn(order);
        when(orderMapper.forceCancelActiveOrder(eq(701L), anyString(), any())).thenReturn(1);
        when(itemMapper.releaseLockedStock(105L, 1)).thenReturn(1);

        assertThatThrownBy(() -> moderationService.forceCancelOrderWithFault(1L, 701L, 999L, "无效违约方"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        moderationService.forceCancelOrderWithFault(1L, 701L, 20L, "买家面交放鸽子");

        verify(userMapper).adjustCreditScore(20L, -3);
        verify(itemMapper).releaseLockedStock(105L, 1);
        verify(itemCacheEvictor).evictItemAfterCommit(105L);
        verify(notificationService).notifyUser(eq(20L), eq(NotificationType.ORDER_CANCELLED), anyString(), anyString(), eq("ORDER"), eq(701L));
        verify(notificationService).notifyUser(eq(10L), eq(NotificationType.ORDER_CANCELLED), anyString(), anyString(), eq("ORDER"), eq(701L));
    }

    private UserEntity user(Long id, UserRole role, UserStatus status) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setNickname("用户" + id);
        u.setRole(role);
        u.setStatus(status);
        u.setCreditScore(100);
        return u;
    }

    private ItemEntity item(Long id, Long sellerId, ItemStatus status) {
        ItemEntity e = new ItemEntity();
        e.setId(id);
        e.setSellerId(sellerId);
        e.setTitle("商品" + id);
        e.setStatus(status);
        return e;
    }

    private OrderEntity activeOrder(Long id, Long itemId, Long buyerId, Long sellerId, int qty) {
        OrderEntity o = new OrderEntity();
        o.setId(id);
        o.setOrderNo("ORD" + id);
        o.setItemId(itemId);
        o.setBuyerId(buyerId);
        o.setSellerId(sellerId);
        o.setQuantity(qty);
        o.setStatus(OrderStatus.MEETUP_PENDING.name());
        return o;
    }
}
