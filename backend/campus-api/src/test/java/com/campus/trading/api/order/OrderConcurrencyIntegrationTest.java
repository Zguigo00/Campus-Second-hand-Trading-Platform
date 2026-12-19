package com.campus.trading.api.order;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.idempotent.IdempotencyTokenService;
import com.campus.trading.domain.event.OutboxEventEntity;
import com.campus.trading.domain.event.OutboxEventMapper;
import com.campus.trading.domain.event.OutboxEventStatus;
import com.campus.trading.domain.event.OutboxRelayScheduler;
import com.campus.trading.domain.item.ItemCacheService;
import com.campus.trading.domain.item.ItemCondition;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.order.OrderDetailData;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.order.OrderTimeoutConsumer;
import com.campus.trading.domain.order.PlaceOrderCommand;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@EnabledIf("isDockerAvailable")
class OrderConcurrencyIntegrationTest {

    private static MySQLContainer<?> mysql;
    private static GenericContainer<?> redisCache;
    private static GenericContainer<?> redisState;

    @Autowired
    private OrderService orderService;
    @Autowired
    private IdempotencyTokenService idempotencyTokenService;
    @Autowired
    private OutboxRelayScheduler outboxRelayScheduler;
    @Autowired
    private OrderTimeoutConsumer orderTimeoutConsumer;
    @Autowired
    private ItemCacheService itemCacheService;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private ItemMapper itemMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        mysql = new MySQLContainer<>("mysql:8.0.40")
                .withDatabaseName("campus_trading_it")
                .withUsername("campus_it")
                .withPassword("campus_it_pass")
                .withEnv("TZ", "Asia/Shanghai");
        redisCache = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
        redisState = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
        mysql.start();
        redisCache.start();
        redisState.start();

        registry.add("spring.datasource.url", () -> mysql.getJdbcUrl()
                + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false");
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("app.redis.cache.host", redisCache::getHost);
        registry.add("app.redis.cache.port", () -> redisCache.getMappedPort(6379));
        registry.add("app.redis.state.host", redisState::getHost);
        registry.add("app.redis.state.port", () -> redisState.getMappedPort(6379));
        registry.add("app.order.confirm-timeout", () -> "PT1S");
        registry.add("app.order.outbox-poll-interval-ms", () -> "3600000");
        registry.add("app.order.delay-poll-interval-ms", () -> "3600000");
        registry.add("app.order.db-fallback-interval-ms", () -> "3600000");
        registry.add("app.item.view-sync-enabled", () -> "false");
        registry.add("app.media.orphan-cleanup-enabled", () -> "false");
    }

    @AfterAll
    static void stopContainers() {
        if (redisState != null) {
            redisState.stop();
        }
        if (redisCache != null) {
            redisCache.stop();
        }
        if (mysql != null) {
            mysql.stop();
        }
    }

    static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Test
    void fiftyConcurrentBuyersCompeteForSingleStockItemWithZeroOversell() throws Exception {
        UserEntity seller = seedUser("seller-50");
        ItemEntity scarceItem = seedItem(seller.getId(), 1);
        int concurrency = 50;
        List<Long> buyerIds = new ArrayList<>(concurrency);
        for (int i = 0; i < concurrency; i++) {
            buyerIds.add(seedUser("buyer-" + i).getId());
        }

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(concurrency);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger expectedConflicts = new AtomicInteger();
        AtomicInteger unexpectedErrors = new AtomicInteger();

        for (Long buyerId : buyerIds) {
            String idemToken = idempotencyTokenService.issueToken(buyerId);
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(10, TimeUnit.SECONDS);
                    if (!idempotencyTokenService.consumeToken(idemToken, buyerId)) {
                        unexpectedErrors.incrementAndGet();
                        return;
                    }
                    orderService.placeOrder(buyerId, new PlaceOrderCommand(scarceItem.getId(), 1, 1L, "课间自提"));
                    succeeded.incrementAndGet();
                } catch (BusinessException ex) {
                    if (ex.getErrorCode() == ErrorCode.ITEM_OUT_OF_STOCK || ex.getErrorCode() == ErrorCode.CONFLICT) {
                        expectedConflicts.incrementAndGet();
                    } else {
                        unexpectedErrors.incrementAndGet();
                    }
                } catch (Throwable t) {
                    unexpectedErrors.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(unexpectedErrors.get()).isZero();
        assertThat(succeeded.get()).isEqualTo(1);
        assertThat(expectedConflicts.get()).isEqualTo(concurrency - 1);

        ItemEntity reloaded = itemMapper.selectById(scarceItem.getId());
        assertThat(reloaded.getStock()).isEqualTo(0);
        assertThat(reloaded.getLockedStock()).isEqualTo(1);
        assertThat(reloaded.getStatus()).isEqualTo(ItemStatus.LOCKED);

        List<OrderEntity> orders = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getItemId, scarceItem.getId()));
        assertThat(orders).hasSize(1);

        List<OutboxEventEntity> outbox = outboxEventMapper.selectList(new LambdaQueryWrapper<OutboxEventEntity>()
                .eq(OutboxEventEntity::getAggregateId, String.valueOf(orders.getFirst().getId())));
        assertThat(outbox).hasSize(1);
        assertThat(outbox.getFirst().getStatus()).isEqualTo(OutboxEventStatus.PENDING.name());
    }

    @Test
    void duplicateIdempotencyKeyIsRejectedAtomicallyByRealRedisLuaScript() throws Exception {
        Long buyerId = seedUser("idem-buyer").getId();
        String token = idempotencyTokenService.issueToken(buyerId);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger consumed = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    if (idempotencyTokenService.consumeToken(token, buyerId)) {
                        consumed.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(15, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(consumed.get()).isEqualTo(1);
    }

    @Test
    void outboxRelayAndRedisDelayQueueAutoCancelExpiredOrderIdempotently() throws Exception {
        UserEntity seller = seedUser("timeout-seller");
        UserEntity buyer = seedUser("timeout-buyer");
        ItemEntity item = seedItem(seller.getId(), 1);

        OrderDetailData order = orderService.placeOrder(buyer.getId(), new PlaceOrderCommand(item.getId(), 1, 1L, null));
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING_CONFIRM);

        outboxRelayScheduler.relayPendingEvents();
        OutboxEventEntity sent = outboxEventMapper.selectOne(new LambdaQueryWrapper<OutboxEventEntity>()
                .eq(OutboxEventEntity::getAggregateId, String.valueOf(order.id())));
        assertThat(sent).isNotNull();
        assertThat(sent.getStatus()).isEqualTo(OutboxEventStatus.SENT.name());

        long deadline = System.currentTimeMillis() + 5_000L;
        OrderEntity reloadedOrder = orderMapper.selectById(order.id());
        while (System.currentTimeMillis() < deadline && !OrderStatus.CANCELLED.name().equals(reloadedOrder.getStatus())) {
            Thread.sleep(200L);
            orderTimeoutConsumer.pollDelayQueue();
            reloadedOrder = orderMapper.selectById(order.id());
        }
        assertThat(reloadedOrder.getStatus()).isEqualTo(OrderStatus.CANCELLED.name());

        ItemEntity reloadedItem = itemMapper.selectById(item.getId());
        assertThat(reloadedItem.getStock()).isEqualTo(1);
        assertThat(reloadedItem.getLockedStock()).isEqualTo(0);
        assertThat(reloadedItem.getStatus()).isEqualTo(ItemStatus.ON_SALE);

        UserEntity reloadedSeller = userMapper.selectById(seller.getId());
        assertThat(reloadedSeller.getCreditScore()).isEqualTo(99);

        // Repeat cancel must remain a strict no-op
        assertThat(orderService.cancelExpiredOrder(order.id(), OrderStatus.PENDING_CONFIRM)).isFalse();
        assertThat(itemMapper.selectById(item.getId()).getStock()).isEqualTo(1);
        assertThat(userMapper.selectById(seller.getId()).getCreditScore()).isEqualTo(99);
    }

    @Test
    void realRedisLuaDrainHashAtomicallyFlushesAndResetsViewDeltas() {
        long testItemId = 90001L;
        for (int i = 0; i < 5; i++) {
            itemCacheService.recordView(testItemId);
        }
        Map<Long, Long> firstDrain = itemCacheService.drainViewDeltas();
        Map<Long, Long> secondDrain = itemCacheService.drainViewDeltas();

        assertThat(firstDrain).containsEntry(testItemId, 5L);
        assertThat(secondDrain).isEmpty();
    }

    @Test
    void offShelfLockedItemTransitionsToSoldOnCompleteAndStaysOffShelfOnCancel() {
        UserEntity seller = seedUser("shelf-seller");
        UserEntity buyer = seedUser("shelf-buyer");

        // Case 1: LOCKED -> OFF_SHELF -> COMPLETED -> SOLD
        ItemEntity item1 = seedItem(seller.getId(), 1);
        OrderDetailData order1 = orderService.placeOrder(buyer.getId(), new PlaceOrderCommand(item1.getId(), 1, 1L, null));
        ItemEntity patch1 = new ItemEntity();
        patch1.setId(item1.getId());
        patch1.setStatus(ItemStatus.OFF_SHELF);
        patch1.setVersion(itemMapper.selectById(item1.getId()).getVersion());
        assertThat(itemMapper.updateById(patch1)).isEqualTo(1);

        orderService.confirmOrder(seller.getId(), order1.id(), 1L, "图书馆");
        orderService.completeOrder(buyer.getId(), order1.id(), null);

        ItemEntity completedItem = itemMapper.selectById(item1.getId());
        assertThat(completedItem.getStock()).isEqualTo(0);
        assertThat(completedItem.getLockedStock()).isEqualTo(0);
        assertThat(completedItem.getStatus()).isEqualTo(ItemStatus.SOLD);

        // Case 2: LOCKED -> OFF_SHELF -> CANCELLED -> stays OFF_SHELF (never relisted)
        ItemEntity item2 = seedItem(seller.getId(), 1);
        OrderDetailData order2 = orderService.placeOrder(buyer.getId(), new PlaceOrderCommand(item2.getId(), 1, 1L, null));
        ItemEntity patch2 = new ItemEntity();
        patch2.setId(item2.getId());
        patch2.setStatus(ItemStatus.OFF_SHELF);
        patch2.setVersion(itemMapper.selectById(item2.getId()).getVersion());
        assertThat(itemMapper.updateById(patch2)).isEqualTo(1);

        orderService.cancelPendingByBuyer(buyer.getId(), order2.id(), "不需要了");

        ItemEntity cancelledItem = itemMapper.selectById(item2.getId());
        assertThat(cancelledItem.getStock()).isEqualTo(1);
        assertThat(cancelledItem.getLockedStock()).isEqualTo(0);
        assertThat(cancelledItem.getStatus()).isEqualTo(ItemStatus.OFF_SHELF);
    }

    private UserEntity seedUser(String prefix) {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        UserEntity user = new UserEntity();
        user.setStudentNo("S" + tag);
        user.setEmail(prefix + "." + tag + "@campus.edu");
        user.setPasswordHash("$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha");
        user.setNickname(prefix);
        user.setCollegeId(1L);
        user.setRole(UserRole.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreditScore(100);
        userMapper.insert(user);
        return user;
    }

    private ItemEntity seedItem(Long sellerId, int stock) {
        ItemEntity item = new ItemEntity();
        item.setSellerId(sellerId);
        item.setCategoryId(1L);
        item.setCollegeId(1L);
        item.setPickupPointId(1L);
        item.setTitle("高并发孤品测试商品");
        item.setDescription("成色极新，仅此一件，支持校内自提点当面验货");
        item.setPrice(new BigDecimal("49.90"));
        item.setItemCondition(ItemCondition.LIKE_NEW);
        item.setStock(stock);
        item.setLockedStock(0);
        item.setStatus(ItemStatus.ON_SALE);
        item.setViewCount(0L);
        item.setVersion(0);
        itemMapper.insert(item);
        return item;
    }
}
