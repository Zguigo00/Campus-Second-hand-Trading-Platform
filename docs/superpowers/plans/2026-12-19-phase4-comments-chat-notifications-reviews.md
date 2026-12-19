# Phase 4: Item Comments, Real-Time WebSocket (STOMP) Chat, In-App Notification Center & Bidirectional Reviews

> **For agentic workers:** Execute tasks inline (`native`) with strict TDD (failing test first -> minimal fix -> full test pass), committing and pushing to `origin/main` after each task, followed by one fresh whole-branch code review and fix pass.

**Goal:** Deliver the complete campus social-trust and messaging layer: dedicated `sys_notifications` in-app notification center (decoupled from private chat), two-level item public Q&A comments with DFA filtering, real-time buyer-seller private chat over Spring WebSocket + STOMP with strict `CONNECT`-frame JWT authentication & `token_valid_after` validation, bidirectional post-completion order reviews with atomic credit score/positive-rate updates, and the Vue 3 real-time UI.

**Architecture:**
- `RealtimeMessageGateway` in `campus-domain` decouples domain services (`NotificationService`, `ChatService`) from WebSocket transport; `StompRealtimeGateway` in `campus-api` dispatches to `/user/{userId}/queue/notifications` and `/user/{userId}/queue/chat` strictly **after DB commit**.
- WebSocket endpoint `/ws` permits HTTP Upgrade in `SecurityConfig`, while `StompJwtChannelInterceptor` strictly enforces valid, non-revoked JWT Bearer authentication on STOMP `CONNECT` and prevents cross-user private queue subscriptions.
- Order lifecycle mutations in `OrderService` emit notifications into `sys_notifications` so system alerts never pollute buyer-seller chat history.

---

## Task 1: In-App Notification Center (`sys_notifications`) & Order Notification Hooks

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/realtime/RealtimeMessageGateway.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/notification/NotificationType.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/notification/NotificationEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/notification/NotificationMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/notification/NotificationData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/notification/NotificationService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/NotificationController.java`
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/order/OrderService.java` (emit `ORDER_*` notifications on place/confirm/cancel/reject/complete/mutual-cancel/timeout)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/notification/NotificationServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/NotificationControllerTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 2: Item Two-Level Public Comments (`item_comments`)

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/comment/ItemCommentEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/comment/ItemCommentMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/comment/ItemCommentData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/comment/ItemCommentService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/comment/CreateCommentRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ItemCommentController.java`
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/config/SecurityConfig.java` (allow public `GET /api/items/{id}/comments`)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/comment/ItemCommentServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/ItemCommentControllerTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 3: Real-Time Buyer-Seller Private Chat & Spring WebSocket (STOMP) with JWT Auth

**Files:**
- Modify: `backend/campus-api/pom.xml` (add `spring-boot-starter-websocket`)
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatSessionEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatMessageEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatSessionMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatMessageMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatSessionData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatMessageData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/chat/ChatService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/websocket/StompUserPrincipal.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/websocket/StompJwtChannelInterceptor.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/websocket/WebSocketConfig.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/websocket/StompRealtimeGateway.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/chat/OpenChatSessionRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/chat/SendChatMessageRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ChatController.java`
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/config/SecurityConfig.java` (permit `/ws` HTTP upgrade handshake)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/chat/ChatServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/websocket/StompJwtChannelInterceptorTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 4: Bidirectional Order Reviews & Atomic Credit Scoring (`order_reviews`)

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/review/OrderReviewEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/review/OrderReviewMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/review/OrderReviewData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/review/UserReputationData.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/review/ReviewService.java`
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/user/UserMapper.java` (add `applyReviewMetrics`)
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/review/CreateReviewRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ReviewController.java`
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/config/SecurityConfig.java` (allow public `GET /api/users/{id}/reviews`)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/review/ReviewServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/ReviewControllerTest.java`

**Verification:** `mvn -f backend/pom.xml test -B` passes; commit & push.

---

## Task 5: Vue 3 Frontend Comments, Real-Time STOMP Chat, Notification Center & Review UI

**Files:**
- Modify: `frontend/package.json` (add `@stomp/stompjs`)
- Create: `frontend/src/api/notifications.ts`
- Create: `frontend/src/api/comments.ts`
- Create: `frontend/src/api/chat.ts`
- Create: `frontend/src/api/reviews.ts`
- Create: `frontend/src/realtime/stompClient.ts`
- Create: `frontend/src/stores/realtime.ts`
- Create: `frontend/src/views/ChatView.vue`
- Create: `frontend/src/views/NotificationsView.vue`
- Modify: `frontend/src/views/ItemDetailView.vue` (add contact-seller button + two-level Q&A comment section)
- Modify: `frontend/src/views/OrderDetailView.vue` (add post-completion bidirectional review form & display)
- Modify: `frontend/src/layouts/MainLayout.vue` (add live unread notification bell + chat nav badge, auto-connect STOMP when authenticated)
- Modify: `frontend/src/router/index.ts` (register `/chat` and `/notifications`)
- Create: `frontend/src/realtime/__tests__/stompUrl.spec.ts`
- Create: `frontend/src/views/__tests__/reviewHelper.spec.ts`

**Verification:** `npm --prefix frontend run type-check && npm --prefix frontend test && npm --prefix frontend run build`; commit & push.
