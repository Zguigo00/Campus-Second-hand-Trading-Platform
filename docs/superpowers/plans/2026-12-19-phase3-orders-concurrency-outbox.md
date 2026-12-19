# Phase 3: High-Concurrency Ordering, Non-Payment Meetup State Machine & Outbox Delay Queue

> **For agentic workers:** Execute tasks inline (`native`) with strict TDD (failing test first -> minimal fix -> full test pass), committing and pushing to `origin/main` after each task, followed by one fresh whole-branch code review and fix pass.

**Goal:** Deliver the platform's core Java backend highlight — zero-oversell high-concurrency ordering for scarce campus second-hand items (Idempotency Lua + Distributed Lock Lua outside `@Transactional` + MySQL CAS optimistic lock), the complete non-payment offline campus meetup order state machine (24h seller confirm timeout, 6-digit verify code, 7d meetup protection window, mutual cancellation), Transactional Outbox + `redis-state` ZSet delay queue (+ MySQL fallback + optional RabbitMQ profile), Testcontainers 50-thread concurrency verification, and the Vue 3 order booking & fulfillment UI.

**Architecture:**
- Lock acquisition (`lock:item:{itemId}`) wraps `TransactionTemplate` in `OrderService` so the distributed lock covers the entire MySQL transaction including commit.
- Every stock mutation (`deductStockForOrder`, `releaseLockedStock`, `consumeLockedStockOnComplete`) and order transition (`PENDING_CONFIRM -> MEETUP_PENDING/CANCELLED`, `MEETUP_PENDING -> COMPLETED/CANCELLED`) uses atomic conditional SQL so concurrent actions and timeout consumers remain strictly idempotent.
- Same-transaction `outbox_events` rows feed `OutboxRelayScheduler` -> `DomainEventPublisher` (`OutboxRedisDelayPublisher` on `redis-state` ZSet `delay:orders:timeout`, plus `OrderTimeoutConsumer` Lua atomic pop + low-frequency MySQL fallback scanner).
- `verifyCode` (6-digit `SecureRandom`) is returned ONLY to the buyer while status is `MEETUP_PENDING` and verified in constant time when the seller completes the order.

---

## Task 1: Order/Outbox Entities, Atomic SQL Mappers, Properties & Delay Lua Script

**Files:**
- Create: `backend/campus-common/src/main/resources/lua/pop_due_delay_events.lua`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderStatus.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderProperties.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/OutboxEventType.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/OutboxEventStatus.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/OutboxEventEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/OutboxEventMapper.java`
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/item/ItemMapper.java` (add `deductStockForOrder`, `releaseLockedStock`, `consumeLockedStockOnComplete`)
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/user/UserMapper.java` (add `adjustCreditScore` bounded `[0, 150]`)
- Modify: `backend/campus-api/src/main/resources/application.yml` (add `app.order.*` and `app.messaging.mode`)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/order/OrderMapperAnnotationsTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 2: Core OrderService — 3-Layer High-Concurrency Placement & Meetup State Machine

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/PlaceOrderCommand.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderDetailData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderSummaryData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderService.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/order/OrderServiceTest.java` (covers self-purchase rejection, CAS stock conflict -> `ITEM_OUT_OF_STOCK`, lock-outside-tx + fail-open on Redis lock outage, confirm + 6-digit code privacy, buyer cancel & seller reject stock release without credit penalty, timeout cancel idempotency + seller `-1` credit penalty, `OFF_SHELF`/`REMOVED` non-relist invariant, complete by buyer vs seller verify code + `SOLD` transition, mutual cancel request/approve/reject)

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 3: Transactional Outbox Relay, Redis ZSet Delay Queue Consumer, RabbitMQ Profile & OrderController

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/OutboxRedisDelayPublisher.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/OutboxRelayScheduler.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderTimeoutConsumer.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/order/CreateOrderRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/order/ConfirmOrderRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/order/CancelOrderRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/order/CompleteOrderRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/OrderController.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/event/OutboxAndDelayQueueTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/OrderControllerSecurityTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 4: Testcontainers (MySQL 8 + Redis 7) 50-Thread Zero-Oversell & Outbox Integration Tests

**Files:**
- Modify: `backend/campus-api/pom.xml` (verify Testcontainers test dependencies already present; add `org.testcontainers:testcontainers` if needed for `GenericContainer` Redis 7)
- Create: `backend/campus-api/src/test/java/com/campus/trading/api/order/OrderConcurrencyIntegrationTest.java`
  - Docker-guarded (`@EnabledIf("isDockerAvailable")`) so local Windows without Docker Desktop skips cleanly and GitHub Actions Ubuntu CI runs full real MySQL 8 + Redis 7 container tests:
    1. 50 concurrent buyers competing for `stock = 1` item -> exactly 1 order, `stock = 0`, `locked_stock = 1`, `status = LOCKED`, 1 outbox row.
    2. Duplicate `Idempotency-Key` via real Redis Lua script -> only 1 succeeds, replay rejected.
    3. End-to-end Outbox relay -> Redis ZSet delay queue (`pop_due_delay_events.lua`) -> idempotent timeout cancel -> stock restored to `1`/`ON_SALE`, seller credit `-1`, repeat cancel is a no-op.
    4. Real Redis execution of `drain_hash.lua` (`ItemCacheService`).

**Verification:** `mvn -f backend/pom.xml test -B` locally + verify green on GitHub Actions Ubuntu CI (where Docker runs all 4 Testcontainers scenarios!); commit & push.

---

## Task 5: Vue 3 Frontend Order Booking, My Orders & Meetup Verification UI

**Files:**
- Create: `frontend/src/api/orders.ts`
- Create: `frontend/src/views/orderActions.ts` (pure testable helper for order status labels, role-based action permissions, verify code visibility, countdown formatting)
- Create: `frontend/src/views/MyOrdersView.vue`
- Create: `frontend/src/views/OrderDetailView.vue`
- Modify: `frontend/src/views/ItemDetailView.vue` (replace Phase 3 placeholder with real idempotent lock-order booking dialog)
- Modify: `frontend/src/layouts/MainLayout.vue` (add `我的订单` nav link)
- Modify: `frontend/src/router/index.ts` (register `/orders` and `/orders/:id`)
- Create: `frontend/src/api/__tests__/orders.spec.ts`
- Create: `frontend/src/views/__tests__/orderActions.spec.ts`

**Verification:** `npm --prefix frontend run type-check && npm --prefix frontend test && npm --prefix frontend run build`; commit & push.
