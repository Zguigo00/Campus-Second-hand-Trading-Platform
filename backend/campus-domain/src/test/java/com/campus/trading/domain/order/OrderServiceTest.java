package com.campus.trading.domain.order;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.lock.RedisLuaDistributedLock;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.event.OutboxEventEntity;
import com.campus.trading.domain.event.OutboxEventMapper;
import com.campus.trading.domain.event.OutboxEventStatus;
import com.campus.trading.domain.event.OutboxEventType;
import com.campus.trading.domain.item.ItemCacheEvictor;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemImageMapper;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.reference.PickupPointEntity;
import com.campus.trading.domain.reference.PickupPointMapper;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private ItemMapper itemMapper;
    @Mock
    private ItemImageMapper itemImageMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private PickupPointMapper pickupPointMapper;
    @Mock
    private OutboxEventMapper outboxEventMapper;
    @Mock
    private RedisLuaDistributedLock distributedLock;
    @Mock
    private ItemCacheEvictor itemCacheEvictor;
    @Mock
    private NotificationService notificationService;
    @Mock
    private StorageService storageService;

    private DfaSensitiveWordFilter sensitiveWordFilter;
    private OrderProperties orderProperties;
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        sensitiveWordFilter = new DfaSensitiveWordFilter();
        orderProperties = new OrderProperties();
        orderProperties.setConfirmTimeout(Duration.ofHours(24));
        orderProperties.setMeetupTimeout(Duration.ofDays(7));
        orderProperties.setLockTtl(Duration.ofSeconds(10));

        PlatformTransactionManager txManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);

        lenient().when(itemImageMapper.selectList(any())).thenReturn(List.of());
        lenient().when(userMapper.selectById(10L)).thenReturn(user(10L, "卖家同学", 100));
        lenient().when(userMapper.selectById(20L)).thenReturn(user(20L, "买家同学", 102));
        lenient().when(pickupPointMapper.selectById(1L)).thenReturn(pickupPoint(1L, "图书馆南门", true));
        lenient().when(itemMapper.releaseLockedStock(anyLong(), anyInt())).thenReturn(1);
        lenient().when(itemMapper.consumeLockedStockOnComplete(anyLong(), anyInt())).thenReturn(1);

        orderService = new OrderService(
                orderMapper,
                itemMapper,
                itemImageMapper,
                userMapper,
                pickupPointMapper,
                outboxEventMapper,
                distributedLock,
                itemCacheEvictor,
                notificationService,
                storageService,
                sensitiveWordFilter,
                orderProperties,
                txTemplate
        );
    }

    @Test
    void placeOrderAcquiresLockDeductsStockInsertsOutboxAndReleasesLock() {
        ItemEntity item = onSaleItem(100L, 10L, 1, 3);
        when(distributedLock.tryLock(eq("lock:item:100"), any(Duration.class))).thenReturn(Optional.of("tok-1"));
        when(itemMapper.selectById(100L)).thenReturn(item);
        when(itemMapper.deductStockForOrder(100L, 1, 3)).thenReturn(1);
        doAnswer(inv -> {
            OrderEntity e = inv.getArgument(0);
            e.setId(501L);
            return 1;
        }).when(orderMapper).insert(any(OrderEntity.class));

        OrderDetailData result = orderService.placeOrder(20L, new PlaceOrderCommand(100L, 1, 1L, "明天下午3点"));

        assertThat(result.id()).isEqualTo(501L);
        assertThat(result.status()).isEqualTo(OrderStatus.PENDING_CONFIRM);
        assertThat(result.totalPrice()).isEqualByComparingTo("88.50");

        ArgumentCaptor<OutboxEventEntity> outboxCap = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventMapper).insert(outboxCap.capture());
        assertThat(outboxCap.getValue().getEventType()).isEqualTo(OutboxEventType.ORDER_CONFIRM_TIMEOUT.name());
        assertThat(outboxCap.getValue().getAggregateId()).isEqualTo("501");
        assertThat(outboxCap.getValue().getStatus()).isEqualTo(OutboxEventStatus.PENDING.name());

        verify(itemCacheEvictor).evictItemAfterCommit(100L);
        verify(distributedLock).unlock("lock:item:100", "tok-1");
    }

    @Test
    void placeOrderRejectsSelfPurchaseWithoutTouchingStock() {
        ItemEntity item = onSaleItem(100L, 10L, 1, 0);
        when(distributedLock.tryLock(eq("lock:item:100"), any(Duration.class))).thenReturn(Optional.of("tok-self"));
        when(itemMapper.selectById(100L)).thenReturn(item);

        assertThatThrownBy(() -> orderService.placeOrder(10L, new PlaceOrderCommand(100L, 1, 1L, null)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);

        verify(itemMapper, never()).deductStockForOrder(anyLong(), anyInt(), any());
        verify(distributedLock).unlock("lock:item:100", "tok-self");
    }

    @Test
    void placeOrderThrowsItemOutOfStockWhenCasUpdateAffectsZeroRows() {
        ItemEntity item = onSaleItem(100L, 10L, 1, 2);
        when(distributedLock.tryLock(eq("lock:item:100"), any(Duration.class))).thenReturn(Optional.of("tok-cas"));
        when(itemMapper.selectById(100L)).thenReturn(item);
        when(itemMapper.deductStockForOrder(100L, 1, 2)).thenReturn(0);

        assertThatThrownBy(() -> orderService.placeOrder(20L, new PlaceOrderCommand(100L, 1, 1L, null)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ITEM_OUT_OF_STOCK);

        verify(orderMapper, never()).insert(any(OrderEntity.class));
        verify(outboxEventMapper, never()).insert(any(OutboxEventEntity.class));
        verify(distributedLock).unlock("lock:item:100", "tok-cas");
    }

    @Test
    void placeOrderFailsOpenToMysqlCasWhenRedisLockThrows() {
        ItemEntity item = onSaleItem(100L, 10L, 2, 1);
        when(distributedLock.tryLock(eq("lock:item:100"), any(Duration.class)))
                .thenThrow(new RuntimeException("redis-state down"));
        when(itemMapper.selectById(100L)).thenReturn(item);
        when(itemMapper.deductStockForOrder(100L, 2, 1)).thenReturn(1);
        doAnswer(inv -> {
            OrderEntity e = inv.getArgument(0);
            e.setId(502L);
            return 1;
        }).when(orderMapper).insert(any(OrderEntity.class));

        OrderDetailData result = orderService.placeOrder(20L, new PlaceOrderCommand(100L, 2, null, null));

        assertThat(result.id()).isEqualTo(502L);
        assertThat(result.totalPrice()).isEqualByComparingTo("177.00");
        verify(distributedLock, never()).unlock(anyString(), anyString());
    }

    @Test
    void placeOrderAllowsNullPickupPointWhenItemHasNoPresetPickupPoint() {
        ItemEntity item = onSaleItem(101L, 10L, 1, 0);
        item.setPickupPointId(null);
        when(distributedLock.tryLock(eq("lock:item:101"), any(Duration.class))).thenReturn(Optional.of("tok-nopick"));
        when(itemMapper.selectById(101L)).thenReturn(item);
        when(itemMapper.deductStockForOrder(101L, 1, 0)).thenReturn(1);
        doAnswer(inv -> {
            OrderEntity e = inv.getArgument(0);
            e.setId(503L);
            return 1;
        }).when(orderMapper).insert(any(OrderEntity.class));

        OrderDetailData result = orderService.placeOrder(20L, new PlaceOrderCommand(101L, 1, null, "私聊约宿舍楼"));

        assertThat(result.id()).isEqualTo(503L);
        assertThat(result.pickupPointId()).isNull();
        assertThat(result.pickupPointName()).isEqualTo("私聊约定地点");
        verify(pickupPointMapper, never()).selectById(any());
    }

    @Test
    void placeOrderSupportsCustomPickupLocationAndInheritsItemLocation() {
        ItemEntity item = onSaleItem(102L, 10L, 2, 0);
        item.setPickupPointId(null);
        item.setPickupLocation("二食堂门口");
        when(distributedLock.tryLock(eq("lock:item:102"), any(Duration.class)))
                .thenReturn(Optional.of("tok-custom-1"), Optional.of("tok-custom-2"));
        when(itemMapper.selectById(102L)).thenReturn(item);
        when(itemMapper.deductStockForOrder(102L, 1, 0)).thenReturn(1);
        doAnswer(inv -> {
            OrderEntity e = inv.getArgument(0);
            e.setId(504L);
            return 1;
        }).when(orderMapper).insert(any(OrderEntity.class));

        // 1) Buyer specifies custom pickupLocation -> overrides item's pickupLocation
        OrderDetailData overridden = orderService.placeOrder(
                20L, new PlaceOrderCommand(102L, 1, null, "  东区宿舍 3 号楼下  ", "晚自习后")
        );
        assertThat(overridden.pickupLocation()).isEqualTo("东区宿舍 3 号楼下");
        assertThat(overridden.pickupPointName()).isEqualTo("东区宿舍 3 号楼下");

        // 2) Buyer omits pickupLocation (null) -> inherits item's pickupLocation
        OrderDetailData inherited = orderService.placeOrder(
                20L, new PlaceOrderCommand(102L, 1, null, null, null)
        );
        assertThat(inherited.pickupLocation()).isEqualTo("二食堂门口");
        assertThat(inherited.pickupPointName()).isEqualTo("二食堂门口");
        verify(pickupPointMapper, never()).selectById(any());

        // 3) Buyer explicitly clears pickupLocation ("") -> does not inherit item's location
        when(distributedLock.tryLock(eq("lock:item:102"), any(Duration.class))).thenReturn(Optional.of("tok-custom-3"));
        OrderDetailData cleared = orderService.placeOrder(
                20L, new PlaceOrderCommand(102L, 1, null, "   ", null)
        );
        assertThat(cleared.pickupLocation()).isNull();
        assertThat(cleared.pickupPointName()).isEqualTo("私聊约定地点");

        // 4) Sensitive word in custom pickupLocation -> BAD_REQUEST before locking
        assertThatThrownBy(() -> orderService.placeOrder(
                20L, new PlaceOrderCommand(102L, 1, null, "北门刷单点", null)
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void confirmOrderTransitionsToMeetupPendingAndSchedulesMeetupTimeout() {
        OrderEntity pending = pendingOrder(600L, 100L, 20L, 10L, 1);
        OrderEntity confirmed = meetupOrder(600L, 100L, 20L, 10L, 1);
        confirmed.setPickupPointId(null);
        confirmed.setPickupLocation("西操场看台");
        when(orderMapper.selectById(600L)).thenReturn(pending, confirmed);
        when(itemMapper.selectById(100L)).thenReturn(onSaleItem(100L, 10L, 0, 1));
        when(orderMapper.confirmOrder(eq(600L), eq(10L), isNull(), eq("西操场看台"), eq("周三中午12点"), any(LocalDateTime.class), eq(0)))
                .thenReturn(1);

        OrderDetailData sellerView = orderService.confirmOrder(10L, 600L, null, "  西操场看台  ", "周三中午12点");
        assertThat(sellerView.status()).isEqualTo(OrderStatus.MEETUP_PENDING);
        assertThat(sellerView.pickupLocation()).isEqualTo("西操场看台");
        assertThat(sellerView.pickupPointName()).isEqualTo("西操场看台");

        ArgumentCaptor<OutboxEventEntity> outboxCap = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEventMapper).insert(outboxCap.capture());
        assertThat(outboxCap.getValue().getEventType()).isEqualTo(OutboxEventType.ORDER_MEETUP_TIMEOUT.name());
    }

    @Test
    void buyerCancelAndSellerRejectReleaseStockWithoutCreditPenalty() {
        OrderEntity pending = pendingOrder(601L, 100L, 20L, 10L, 1);
        OrderEntity cancelled = pendingOrder(601L, 100L, 20L, 10L, 1);
        cancelled.setStatus(OrderStatus.CANCELLED.name());
        when(orderMapper.selectById(601L)).thenReturn(pending, cancelled);
        when(itemMapper.selectById(100L)).thenReturn(onSaleItem(100L, 10L, 1, 2));
        when(orderMapper.cancelPendingOrder(eq(601L), anyString(), any(LocalDateTime.class), eq(0))).thenReturn(1);

        OrderDetailData detail = orderService.cancelPendingByBuyer(20L, 601L, "临时有事");

        assertThat(detail.status()).isEqualTo(OrderStatus.CANCELLED);
        verify(itemMapper).releaseLockedStock(100L, 1);
        verify(userMapper, never()).adjustCreditScore(anyLong(), anyInt());
        verify(itemCacheEvictor).evictItemAfterCommit(100L);
    }

    @Test
    void completeOrderAllowsSellerDirectlyAndForbidsNonParticipant() {
        OrderEntity meetup = meetupOrder(602L, 100L, 20L, 10L, 1);
        OrderEntity completed = meetupOrder(602L, 100L, 20L, 10L, 1);
        completed.setStatus(OrderStatus.COMPLETED.name());
        when(orderMapper.selectById(602L)).thenReturn(meetup, meetup, completed);
        when(itemMapper.selectById(100L)).thenReturn(onSaleItem(100L, 10L, 0, 2));
        when(orderMapper.completeMeetupOrder(eq(602L), any(LocalDateTime.class), eq(1))).thenReturn(1);

        assertThatThrownBy(() -> orderService.completeOrder(999L, 602L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        OrderDetailData result = orderService.completeOrder(10L, 602L);
        assertThat(result.status()).isEqualTo(OrderStatus.COMPLETED);
        verify(itemMapper).consumeLockedStockOnComplete(100L, 1);
        verify(itemCacheEvictor).evictItemAfterCommit(100L);
    }

    @Test
    void completeOrderAllowsBuyerDirectly() {
        OrderEntity meetup = meetupOrder(608L, 100L, 20L, 10L, 1);
        OrderEntity completed = meetupOrder(608L, 100L, 20L, 10L, 1);
        completed.setStatus(OrderStatus.COMPLETED.name());
        when(orderMapper.selectById(608L)).thenReturn(meetup, completed);
        when(itemMapper.selectById(100L)).thenReturn(onSaleItem(100L, 10L, 0, 2));
        when(orderMapper.completeMeetupOrder(eq(608L), any(LocalDateTime.class), eq(1))).thenReturn(1);

        OrderDetailData result = orderService.completeOrder(20L, 608L);
        assertThat(result.status()).isEqualTo(OrderStatus.COMPLETED);
        verify(itemMapper).consumeLockedStockOnComplete(100L, 1);
    }

    @Test
    void stockReleaseInvariantFailureThrowsInternalErrorToTriggerRollback() {
        OrderEntity pending = pendingOrder(609L, 100L, 20L, 10L, 1);
        when(orderMapper.selectById(609L)).thenReturn(pending);
        when(orderMapper.cancelPendingOrder(eq(609L), anyString(), any(LocalDateTime.class), eq(0))).thenReturn(1);
        when(itemMapper.releaseLockedStock(100L, 1)).thenReturn(0);

        assertThatThrownBy(() -> orderService.cancelPendingByBuyer(20L, 609L, "取消"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INTERNAL_ERROR);
    }

    @Test
    void mutualCancelRequiresCounterpartyApprovalBeforeReleasingStock() {
        OrderEntity meetup = meetupOrder(603L, 100L, 20L, 10L, 1);
        meetup.setCancelRequestedBy(20L);
        meetup.setCancelReason("时间不合");
        OrderEntity cancelled = meetupOrder(603L, 100L, 20L, 10L, 1);
        cancelled.setStatus(OrderStatus.CANCELLED.name());

        when(orderMapper.selectById(603L)).thenReturn(meetup, meetup, cancelled);
        when(itemMapper.selectById(100L)).thenReturn(onSaleItem(100L, 10L, 1, 2));
        when(orderMapper.approveMeetupCancel(eq(603L), eq(10L), any(LocalDateTime.class), eq(1))).thenReturn(1);

        // Requester cannot self-approve
        assertThatThrownBy(() -> orderService.approveMeetupCancel(20L, 603L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        OrderDetailData result = orderService.approveMeetupCancel(10L, 603L);
        assertThat(result.status()).isEqualTo(OrderStatus.CANCELLED);
        verify(itemMapper).releaseLockedStock(100L, 1);
        verify(userMapper, never()).adjustCreditScore(anyLong(), anyInt());
    }

    @Test
    void cancelExpiredPendingOrderIsIdempotentAndDeductsSellerCreditOnce() {
        OrderEntity expired = pendingOrder(604L, 100L, 20L, 10L, 1);
        expired.setConfirmExpireAt(LocalDateTime.now(OrderService.APP_ZONE).minusMinutes(5));
        when(orderMapper.selectById(604L)).thenReturn(expired);
        when(orderMapper.cancelExpiredPendingOrder(eq(604L), anyString(), any(LocalDateTime.class)))
                .thenReturn(1, 0);

        boolean first = orderService.cancelExpiredOrder(604L, OrderStatus.PENDING_CONFIRM);
        boolean second = orderService.cancelExpiredOrder(604L, OrderStatus.PENDING_CONFIRM);

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        verify(itemMapper).releaseLockedStock(100L, 1);
        verify(userMapper).adjustCreditScore(10L, -1);
        verify(itemCacheEvictor).evictItemAfterCommit(100L);
    }

    @Test
    void getOrderDetailForbidsUnrelatedThirdParty() {
        OrderEntity order = pendingOrder(605L, 100L, 20L, 10L, 1);
        when(orderMapper.selectById(605L)).thenReturn(order);

        assertThatThrownBy(() -> orderService.getOrderDetail(999L, 605L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void notificationFailureDoesNotRollbackExpiredOrderCancellation() {
        OrderEntity order = pendingOrder(606L, 100L, 20L, 10L, 1);
        order.setConfirmExpireAt(LocalDateTime.now(OrderService.APP_ZONE).minusMinutes(5));
        when(orderMapper.selectById(606L)).thenReturn(order);
        when(orderMapper.cancelExpiredPendingOrder(eq(606L), anyString(), any()))
                .thenReturn(1);
        doThrow(new RuntimeException("notification db glitch"))
                .when(notificationService).notifyUserAfterCommitSafely(anyLong(), any(), anyString(), anyString(), anyString(), anyLong());

        boolean cancelled = orderService.cancelExpiredOrder(606L, OrderStatus.PENDING_CONFIRM);

        assertThat(cancelled).isTrue();
        verify(itemMapper).releaseLockedStock(100L, 1);
        verify(userMapper).adjustCreditScore(10L, -1);
    }

    private ItemEntity onSaleItem(Long id, Long sellerId, int stock, int version) {
        ItemEntity item = new ItemEntity();
        item.setId(id);
        item.setSellerId(sellerId);
        item.setTitle("高数辅导书");
        item.setPrice(new BigDecimal("88.50"));
        item.setStock(stock);
        item.setLockedStock(0);
        item.setStatus(ItemStatus.ON_SALE);
        item.setPickupPointId(1L);
        item.setVersion(version);
        return item;
    }

    private OrderEntity pendingOrder(Long id, Long itemId, Long buyerId, Long sellerId, int qty) {
        OrderEntity o = new OrderEntity();
        o.setId(id);
        o.setOrderNo("ORD20261219160000" + id);
        o.setItemId(itemId);
        o.setBuyerId(buyerId);
        o.setSellerId(sellerId);
        o.setQuantity(qty);
        o.setUnitPrice(new BigDecimal("88.50"));
        o.setTotalPrice(new BigDecimal("88.50").multiply(BigDecimal.valueOf(qty)));
        o.setStatus(OrderStatus.PENDING_CONFIRM.name());
        o.setPickupPointId(1L);
        o.setConfirmExpireAt(LocalDateTime.now(OrderService.APP_ZONE).plusHours(20));
        o.setVersion(0);
        o.setCreatedAt(LocalDateTime.now(OrderService.APP_ZONE));
        return o;
    }

    private OrderEntity meetupOrder(Long id, Long itemId, Long buyerId, Long sellerId, int qty) {
        OrderEntity o = pendingOrder(id, itemId, buyerId, sellerId, qty);
        o.setStatus(OrderStatus.MEETUP_PENDING.name());
        o.setMeetupExpireAt(LocalDateTime.now(OrderService.APP_ZONE).plusDays(7));
        o.setVersion(1);
        return o;
    }

    private UserEntity user(Long id, String nickname, int credit) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setNickname(nickname);
        u.setCreditScore(credit);
        return u;
    }

    private PickupPointEntity pickupPoint(Long id, String name, boolean enabled) {
        PickupPointEntity p = new PickupPointEntity();
        p.setId(id);
        p.setName(name);
        p.setEnabled(enabled);
        return p;
    }
}
