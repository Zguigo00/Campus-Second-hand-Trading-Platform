# Phase 2: 商品发布、R2 预签名直传与高并发检索缓存 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现闲置商品全生命周期（Cloudflare R2 预签名直传与孤儿清理、商品发布/编辑/上下架与在途锁定保护、多维检索与高并发三级防穿透/击穿/雪崩详情缓存、浏览量异步落库与热门榜单，以及对应 Vue 3 前端交互页面）。

**Architecture:** 在 Phase 1 多模块与双 Redis 架构上扩展 `media` 和 `item` 两个领域切片。商品写路径通过 `MediaUploadService` 校验图片归属并标记已绑定、通过 `DfaSensitiveWordFilter` 校验标题与描述、通过事务后回调 `afterCommit` 淘汰 `redis-cache`；商品读路径基于 `redis-cache`（30–35 分钟随机抖动 TTL、2 分钟空值占位）与 `redis-state` 分布式互斥锁防止击穿，浏览增量通过 Lua 原子交换批量刷回 MySQL。

**Tech Stack:** Java 21, Spring Boot 3.4.5, MyBatis-Plus 3.5.9, MySQL 8.0 (`ngram` FULLTEXT), Redis 7 (`cacheRedisTemplate` + `stateRedisTemplate`), AWS SDK v2 S3 (R2/MinIO), JUnit 5, Vue 3, TypeScript, Element Plus, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-19-campus-trading-platform-design.md` (§5.2)

---

## Global Constraints

- 严格遵守双 Redis 隔离：商品详情缓存、空值占位、浏览增量与热门榜单仅写入 `@Qualifier("cacheRedisTemplate")`，缓存重建互斥锁与限流仅写入 `@Qualifier("stateRedisTemplate")`。
- 图片直传强制使用预签名 PUT URL（前端直传 R2/MinIO，严禁上传文件流经 ECS 后端；浏览器向 R2 发 PUT 时不得附带后端 `Authorization` 头）。
- 商品图片数限制 `1..9` 张，价格 `> 0`，库存 `>= 1`；存在在途订单（`locked_stock > 0`）时禁止修改标题、描述、售价、原价、成色、分类、学院、自提点、图片或删除商品，仅允许下架剩余库存或调增剩余 `stock`。
- 非公开商品（`OFF_SHELF` / `REMOVED`）仅卖家本人与 `ADMIN` 可查看详情，其他访问者返回 `404 NOT_FOUND`。
- 每完成一个 Task 必须跑通全量测试并执行 `git commit` + `git push origin main`。

---

## Review Focus

1. **跨用户盗用已上传 R2 对象键**：攻击者将他人刚上传但尚未绑定的 `items/{victimId}/...` key 提交到自己发布的商品中 → `MediaUploadService.validateAndBindKeys` 必须核验 `owner_user_id == currentUserId`、`bucket_type` 匹配且记录存在，否则抛 `FORBIDDEN`/`BAD_REQUEST`（固定在 **Task 1** 测试）。
2. **越权编辑/下架他人商品**：非卖家尝试调用 `PUT /api/items/{id}`、`off-shelf` 或 `on-shelf` → 必须校验 `seller_id == currentUserId` 并返回 `403 FORBIDDEN`（固定在 **Task 2** 测试）。
3. **在途锁单期间“中途改价/改自提点”**：当商品 `locked_stock > 0` 时卖家尝试修改标题、售价、成色、自提点或调减 `stock` → 必须拒绝（`409 CONFLICT`），同时允许 `off-shelf` 或调增 `stock`（固定在 **Task 2** 测试）。
4. **浏览量刷回 MySQL 时的并发丢失增量**：定时任务将 Redis 浏览增量刷回 MySQL 时，若先 `GET` 再 `DEL` 会丢失刷回期间的新增浏览 → 必须使用原子减扣/Lua 取出并清零（固定在 **Task 3** 测试）。
5. **非公开商品缓存泄漏**：卖家将商品下架（`OFF_SHELF`）或管理员违规下架（`REMOVED`）后，详情缓存必须同步失效，且未登录/非卖家访问 `GET /api/items/{id}` 必须返回 `404` 而非从缓存泄漏商品数据（固定在 **Task 3** 测试）。

---

### Task 1: R2 预签名上传闭环与孤儿对象清理

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/media/MediaUploadEntity.java`, `MediaUploadMapper.java`, `MediaUploadService.java`, `MediaOrphanCleanupScheduler.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/media/PresignUploadRequest.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/MediaController.java`
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/CampusTradingApplication.java` (`@EnableScheduling`)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/media/MediaUploadServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/MediaControllerTest.java`

**Interfaces:**
- Consumes: Phase 1 `StorageService`, `StorageBucketType`, `PresignedUploadResult`, `@RateLimit`
- Produces:
  - `MediaUploadService`: `PresignedUploadResult requestUpload(Long userId, StorageBucketType bucketType, String contentType, long contentLength)`, `void validateAndBindKeys(Long userId, StorageBucketType bucketType, List<String> objectKeys)`, `int cleanupExpiredOrphans(Duration olderThan)`
  - REST Endpoint: `POST /api/media/presign-upload` (authenticated, `@RateLimit`)

- [ ] **Step 1: 编写 `MediaUploadServiceTest` 与 `MediaControllerTest`（RED）**
- [ ] **Step 2: 运行 `mvn -f backend/pom.xml test -B` 确认失败**
- [ ] **Step 3: 实现 `MediaUploadEntity`, `MediaUploadMapper`, `MediaUploadService`, `MediaOrphanCleanupScheduler`, `MediaController`**
- [ ] **Step 4: 运行 `mvn -f backend/pom.xml test -B` 验证全绿**
- [ ] **Step 5: 提交并推送 `origin/main`**

---

### Task 2: 商品发布、编辑、上下架与在途锁定保护

**Files:**
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/item/ItemCondition.java`, `ItemStatus.java`, `ItemEntity.java`, `ItemImageEntity.java`, `ItemMapper.java`, `ItemImageMapper.java`, `ItemCacheEvictor.java`, `ItemService.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/item/CreateItemRequest.java`, `UpdateItemRequest.java`, `ItemResponse.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ItemController.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/item/ItemServiceWriteTest.java`

**Interfaces:**
- Consumes: Task 1 `MediaUploadService`, Phase 1 `DfaSensitiveWordFilter`, `TurnstileVerifier`, `StorageService`
- Produces:
  - `ItemCacheEvictor`: `void evictItemAfterCommit(Long itemId)` (implemented by Task 3 `ItemCacheService`, default no-op fallback if absent)
  - `ItemService`: `ItemDetailData createItem(Long sellerId, CreateItemCommand cmd, String remoteIp)`, `ItemDetailData updateItem(Long sellerId, Long itemId, UpdateItemCommand cmd)`, `void offShelf(Long sellerId, Long itemId)`, `void onShelf(Long sellerId, Long itemId)`, `PageResult<ItemSummaryData> listMyItems(Long sellerId, ItemStatus status, int page, int size)`
  - REST Endpoints: `POST /api/items`, `PUT /api/items/{id}`, `POST /api/items/{id}/off-shelf`, `POST /api/items/{id}/on-shelf`, `GET /api/items/mine`

- [ ] **Step 1: 编写 `ItemServiceWriteTest`（覆盖 DFA 敏感词、图片绑定、越权修改拒绝、`locked_stock > 0` 保护与合法调增库存/下架、终态禁止重上架）（RED）**
- [ ] **Step 2: 运行 `mvn -f backend/pom.xml test -B` 确认失败**
- [ ] **Step 3: 实现商品实体、Mapper、`ItemService` 与 `ItemController` 写接口**
- [ ] **Step 4: 运行 `mvn -f backend/pom.xml test -B` 验证全绿**
- [ ] **Step 5: 提交并推送 `origin/main`**

---

### Task 3: 多维检索、高并发详情缓存（防穿透/击穿/雪崩）与浏览量热门榜单

**Files:**
- Create: `backend/campus-common/src/main/resources/lua/drain_hash_field.lua` (or atomic view flush via Lua)
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/item/ItemCacheService.java`, `ItemQueryService.java`, `ItemViewSyncScheduler.java`, `ItemSearchQuery.java`
- Modify: `backend/campus-domain/src/main/java/com/campus/trading/domain/item/ItemMapper.java` (`incrementViewCount` SQL)
- Modify: `backend/campus-api/src/main/java/com/campus/trading/api/controller/ItemController.java` (add `GET /api/items`, `GET /api/items/hot`, `GET /api/items/{id}`)
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/item/ItemCacheServiceTest.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/item/ItemQueryServiceTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/ItemControllerSecurityTest.java`

**Interfaces:**
- Consumes: Task 2 `ItemEntity`, `ItemMapper`, `ItemImageMapper`, `ItemCacheEvictor`; Phase 1 `cacheRedisTemplate`, `RedisLuaDistributedLock`, `StorageService`, `UserMapper`
- Produces:
  - `ItemCacheService` (implements `ItemCacheEvictor`): `Optional<ItemCacheSnapshot> getOrLoad(Long itemId, Supplier<Optional<ItemCacheSnapshot>> loader)`, `void recordView(Long itemId)`, `Map<Long, Long> drainViewDeltas()`, `List<Long> getHotItemIds(int limit)`, `void evictItemAfterCommit(Long itemId)`
  - `ItemQueryService`: `ItemDetailData getItemDetail(Long itemId, Long viewerUserId, boolean viewerIsAdmin)`, `PageResult<ItemSummaryData> searchItems(ItemSearchQuery query)`, `List<ItemSummaryData> listHotItems(int limit)`
  - REST Endpoints: `GET /api/items`, `GET /api/items/hot`, `GET /api/items/{id}`

- [ ] **Step 1: 编写 `ItemCacheServiceTest`、`ItemQueryServiceTest`、`ItemControllerSecurityTest`（RED）**
- [ ] **Step 2: 运行 `mvn -f backend/pom.xml test -B` 确认失败**
- [ ] **Step 3: 实现 `ItemCacheService`、`ItemViewSyncScheduler`、`ItemQueryService` 与 `ItemController` 读接口**
- [ ] **Step 4: 运行 `mvn -f backend/pom.xml test -B` 验证全绿**
- [ ] **Step 5: 提交并推送 `origin/main`**

---

### Task 4: 前端商品广场、多维筛选、详情页、R2 直传发布页与我的闲置管理

**Files:**
- Create: `frontend/src/api/media.ts`, `frontend/src/api/items.ts`
- Create: `frontend/src/views/ItemDetailView.vue`, `frontend/src/views/PublishItemView.vue`, `frontend/src/views/MyItemsView.vue`
- Modify: `frontend/src/views/HomeView.vue`, `frontend/src/layouts/MainLayout.vue`, `frontend/src/router/index.ts`
- Test: `frontend/src/api/__tests__/media.spec.ts`

**Interfaces:**
- Consumes: Task 1–3 REST endpoints (`/api/media/presign-upload`, `/api/items/**`)
- Produces:
  - `uploadImageDirectly(file, bucketType)`: client-side MIME/size guard + presign + clean direct `PUT` to R2/MinIO without backend `Authorization` header
  - Complete item browse, filter, detail, publish/edit, and seller shelf management UI

- [ ] **Step 1: 编写 `frontend/src/api/__tests__/media.spec.ts`（RED）**
- [ ] **Step 2: 运行 `npm --prefix frontend test` 确认失败**
- [ ] **Step 3: 实现 `media.ts`, `items.ts`, `HomeView.vue`, `ItemDetailView.vue`, `PublishItemView.vue`, `MyItemsView.vue`, 更新 `MainLayout.vue` 与 `router/index.ts`**
- [ ] **Step 4: 运行前端 `type-check` + `test` + `build` 及后端 `mvn -f backend/pom.xml test -B` 全部通过**
- [ ] **Step 5: 提交并推送 `origin/main`**
