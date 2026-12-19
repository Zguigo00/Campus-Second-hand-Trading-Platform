# Phase 1: 基础框架与核心基础设施骨架 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 搭建可编译、可测试、可容器化运行、且前后打通认证闭环的学院二手交易平台基础框架（Maven 多模块后端 + 双 Redis 与 MySQL 8 容器编排 + Flyway 全量表结构 + 双 Token 安全认证 + 高并发基础设施原语 + Vue 3 / Cloudflare Workers Static Assets 前端骨架 + CI）。

**Architecture:** 后端采用 `Java 21 + Spring Boot 3.4` Maven 三模块分层（`campus-common` 公共基础设施、`campus-domain` 领域模型与存储/认证服务、`campus-api` Web/Security/Flyway 启动层），严格隔离 `redis-cache`（纯读缓存 `allkeys-lru`）与 `redis-state`（关键状态 `noeviction` + AOF）。前端采用 `Vue 3 + TypeScript + Element Plus` 托管于 Cloudflare Workers Static Assets，所有业务模块将在本 Phase 骨架之上按 Phase 2–5 增量交付。

**Tech Stack:** Java 21, Spring Boot 3.4.5, Maven 3.9, MyBatis-Plus 3.5.9, MySQL 8.0, Flyway, Redis 7, Spring Security 6, JJWT 0.12.6, AWS SDK v2 S3, SpringDoc OpenAPI 2.8, JUnit 5, Testcontainers, Vue 3, TypeScript, Vite, Element Plus, Pinia, Vitest, Cloudflare Workers Static Assets, Docker Compose, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-19-campus-trading-platform-design.md`

---

## 项目分期路线总览（供上下文参考）
- **Phase 1（本计划）**：基础框架骨架、全量 Schema、认证安全、高并发原语、前端骨架与 CI
- **Phase 2**：商品发布与多维检索、R2 预签名直传与孤儿清理、商品详情多级缓存防穿透/击穿/雪崩、浏览量榜单
- **Phase 3**：孤品并发抢单（幂等 + Lua 分布式锁 + MySQL CAS 乐观锁）、无支付面交订单状态机、Outbox + Redis ZSet 超时自动关单、Testcontainers 并发零超卖集成测试
- **Phase 4**：商品留言、WebSocket(STOMP) 实时私聊、独立站内通知中心与交易互评信用分
- **Phase 5**：举报与私有 R2 凭证查看、用户封禁级联、管理员治理后台与审计日志、2C2G 香港 ECS + Cloudflare 生产部署与 JMeter 压测

---

## Global Constraints

- Java 版本固定为 `21`，Spring Boot 固定为 `3.4.x`（本计划锁定 `3.4.5`），后端严格划分为 `backend/campus-common`、`backend/campus-domain`、`backend/campus-api` 三个 Maven 子模块。
- 生产环境 2C2G 容器硬上限：`cloudflared` `128m`、`campus-backend` `700m`（JVM `-Xms256m -Xmx448m -XX:MaxMetaspaceSize=160m -XX:+UseG1GC -XX:+UseContainerSupport`）、`mysql:8.0` `600m`（`innodb_buffer_pool_size=256M`, `max_connections=100`, `performance_schema=OFF`）、`redis-cache` `100m`（`64mb`, `allkeys-lru`, `--save ""`）、`redis-state` `100m`（`64mb`, `noeviction`, `--appendonly yes`）。
- 严格禁止将任何管理员密码、JWT 密钥、R2 密钥或 Turnstile Secret 提交进 Git 或 Flyway 迁移脚本；生产环境不设公开一键演示账号，首个 `ADMIN` 仅通过环境变量幂等初始化。
- 网站不涉及任何在线支付或模拟支付逻辑；商品表同时维护 `stock` 与 `locked_stock` 及乐观锁 `version`。
- 公开图片与私有举报凭证严格分桶：`campus-items-public`（公开读，MIME 白名单仅 `image/jpeg`、`image/png`、`image/webp`，单文件上限 `5MB`）与 `campus-evidence-private`（私有桶，仅预签名 GET 访问）。
- 前端部署目标为 Cloudflare Workers Static Assets（SPA 模式 `not_found_handling: "single-page-application"`），不选用 Pages 模板或 Pages 命令。
- 每完成一个独立 Task（功能单元），必须先跑通验证命令，再执行 `git commit` 并 `git push origin main`。

---

## Review Focus

1. **日志注入与畸形 `X-Trace-Id` 请求头**：客户端传入含换行符、特殊字符或超长 `X-Trace-Id` 时不得污染 MDC 日志，应校验正则 `^[a-zA-Z0-9-]{1,64}$` 并在非法时重新生成 UUID → 固定在 **Task 1** 测试。
2. **`redis-state` 重启或未命中时的 JWT 撤销兜底**：若 `redis-state` 丢失 `user:token_valid_after:{userId}`，已登出或被封禁用户的旧 Access Token 绝不能重新生效，必须回源 MySQL `users` 表核对 `status` 与 `token_valid_after` 并回填 `redis-state` → 固定在 **Task 3** 测试。
3. **Turnstile 服务端绕过与超时放行**：服务端必须 fail-closed（网络超时/非 2xx 直接拒绝），且严格核对 `success == true`、`action` 匹配、`hostname` 属于允许白名单（生产环境不含 `localhost`）→ 固定在 **Task 3** 测试。
4. **R2 公开桶 XSS 与超限上传风险**：上传 `image/svg+xml`、`text/html` 或超过 `5MB` / `<=0` 字节文件，或使用跨用户对象键前缀时，必须在签发预签名 PUT URL 前直接拒绝 → 固定在 **Task 4** 测试。
5. **前端并发 401 刷新 Token 竞态**：页面同时发出多个请求遇到 Access Token 过期时，若并发触发多次 `/api/auth/refresh`，单次使用的 Refresh Token Rotation 会导致后续请求误判失效把用户踢出登录；Axios 拦截器必须实现 single-flight 刷新队列 → 固定在 **Task 5** 测试。

---

## File Structure Map

```text
.gitignore
.env.example
.github/workflows/ci.yml
deploy/
  mysql/my.cnf
  docker-compose.dev.yml
  docker-compose.prod.yml
backend/
  Dockerfile
  pom.xml
  campus-common/
    pom.xml
    src/main/java/com/campus/trading/common/
      api/Result.java
      api/ErrorCode.java
      exception/BusinessException.java
      web/TraceIdFilter.java
      redis/DualRedisProperties.java
      redis/DualRedisConfig.java
      security/JwtProperties.java
      security/JwtTokenProvider.java
      lock/RedisLuaDistributedLock.java
      ratelimit/RateLimit.java
      ratelimit/RateLimitKeyType.java
      ratelimit/RateLimitAspect.java
      idempotent/Idempotent.java
      idempotent/IdempotencyTokenService.java
      idempotent/IdempotentAspect.java
      sensitive/DfaSensitiveWordFilter.java
    src/main/resources/
      lua/unlock.lua
      lua/sliding_window_rate_limit.lua
      lua/consume_idempotency_token.lua
      sensitive-words.txt
  campus-domain/
    pom.xml
    src/main/java/com/campus/trading/domain/
      config/MybatisPlusConfig.java
      common/BaseEntity.java
      event/DomainEventPublisher.java
      user/UserRole.java
      user/UserStatus.java
      user/UserEntity.java
      user/UserMapper.java
      reference/CollegeEntity.java, CategoryEntity.java, PickupPointEntity.java (+ Mappers)
      auth/TurnstileProperties.java
      auth/TurnstileVerifier.java
      auth/AuthProperties.java
      auth/AuthService.java
      auth/AdminBootstrapRunner.java
      storage/StorageBucketType.java
      storage/StorageProperties.java
      storage/PresignedUploadResult.java
      storage/StorageService.java
      storage/S3StorageService.java
  campus-api/
    pom.xml
    src/main/java/com/campus/trading/api/
      CampusTradingApplication.java
      config/SecurityConfig.java
      security/AuthenticatedUser.java
      security/JwtAuthenticationFilter.java
      advice/GlobalExceptionHandler.java
      controller/HealthController.java
      controller/AuthController.java
      controller/UserController.java
      controller/ReferenceController.java
      dto/auth/*.java
    src/main/resources/
      application.yml
      application-dev.yml
      application-prod.yml
      db/migration/V1__init_schema.sql
      db/migration/V2__seed_reference_data.sql
frontend/
  package.json, tsconfig.json, vite.config.ts, vitest.config.ts, wrangler.jsonc, index.html
  public/_headers
  src/
    main.ts, App.vue
    api/http.ts, api/auth.ts, api/reference.ts
    stores/auth.ts
    router/index.ts
    layouts/MainLayout.vue
    views/HomeView.vue, LoginView.vue, RegisterView.vue, ProfileView.vue
```

---

### Task 1: Maven 多模块工程骨架、统一响应与全局异常基础设施

**Files:**
- Create: `.gitignore`, `.env.example`
- Create: `backend/pom.xml`, `backend/campus-common/pom.xml`, `backend/campus-domain/pom.xml`, `backend/campus-api/pom.xml`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/api/ErrorCode.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/api/Result.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/exception/BusinessException.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/web/TraceIdFilter.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/common/BaseEntity.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/event/DomainEventPublisher.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/CampusTradingApplication.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/advice/GlobalExceptionHandler.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/HealthController.java`
- Create: `backend/campus-api/src/main/resources/application.yml`, `application-dev.yml`, `application-prod.yml`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/web/TraceIdFilterTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/controller/HealthAndExceptionTest.java`

**Interfaces:**
- Consumes: none
- Produces:
  - `Result<T>`: `Result.ok(T data)`, `Result.ok()`, `Result.fail(ErrorCode code)`, `Result.fail(ErrorCode code, String message)`, fields `(int code, String message, T data, String traceId, long timestamp)`
  - `ErrorCode`: enum with `httpStatus` and integer `code` (`SUCCESS(200, 0)`, `BAD_REQUEST(400, 40000)`, `VALIDATION_ERROR(400, 40001)`, `UNAUTHORIZED(401, 40100)`, `TOKEN_EXPIRED(401, 40101)`, `FORBIDDEN(403, 40300)`, `TURNSTILE_FAILED(403, 40301)`, `NOT_FOUND(404, 40400)`, `CONFLICT(409, 40900)`, `IDEMPOTENT_REPLAY(409, 40901)`, `ITEM_OUT_OF_STOCK(409, 40902)`, `RATE_LIMITED(429, 42900)`, `INTERNAL_ERROR(500, 50000)`)
  - `BusinessException(ErrorCode errorCode, String message)`
  - `TraceIdFilter`: `HEADER_NAME = "X-Trace-Id"`, `MDC_KEY = "traceId"`, regex `^[a-zA-Z0-9-]{1,64}$`
  - `DomainEventPublisher`: `void publishDelayed(String eventType, String aggregateId, String payloadJson, Instant executeAt)`

- [ ] **Step 1: 创建 `.gitignore`、`.env.example` 与 Maven 父/子模块 `pom.xml`**
  - `.gitignore` 忽略 `target/`, `node_modules/`, `dist/`, `.env`, `.env.local`, `.idea/`, `*.iml`, `.wrangler/`, `logs/`。
  - `.env.example` 声明全部占位环境变量（`MYSQL_*`, `REDIS_*`, `JWT_SECRET`, `R2_*`, `TURNSTILE_*`, `APP_BOOTSTRAP_ADMIN_*`, `CLOUDFLARE_TUNNEL_TOKEN`），不包含任何真实密钥。
  - `backend/pom.xml` 配置 `spring-boot-starter-parent:3.4.5`、`java.version=21`，声明 `campus-common`、`campus-domain`、`campus-api` 模块及统一依赖版本管理（MyBatis-Plus `3.5.9`、JJWT `0.12.6`、AWS SDK v2 `2.29.52`、SpringDoc `2.8.5`）。

- [ ] **Step 2: 编写 `TraceIdFilterTest` 与 `HealthAndExceptionTest`（失败测试先行）**
  - `TraceIdFilterTest` 断言：
    - `preservesValidTraceIdHeader()`：合法 `X-Trace-Id: req-abc-123` 原样写入响应头与 MDC，并在请求结束后清空 MDC；
    - `replacesInvalidOrInjectedTraceIdHeader()`（Review Focus #1）：含 `\r\n` 换行注入或超过 64 字符的 `X-Trace-Id` 被忽略并替换为新生成的合法 UUID。
  - `HealthAndExceptionTest`（`@WebMvcTest`）断言：
    - `GET /api/health` 返回 HTTP `200`，JSON `code == 0`, `data.status == "UP"`, `traceId` 非空；
    - 抛出 `BusinessException(ErrorCode.RATE_LIMITED, "too fast")` 返回 HTTP `429`、`code == 42900`；
    - 抛出未捕获 `RuntimeException("secret db password")` 返回 HTTP `500`、`code == 50000`，且 `message` 不包含 `"secret db password"`。

- [ ] **Step 3: 运行测试确认失败**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: FAIL（编译失败，目标类尚未实现）

- [ ] **Step 4: 实现 `campus-common` / `campus-domain` / `campus-api` 核心基础类与配置文件**
  - 在 `campus-common` 实现 `ErrorCode`、`Result`（自动从 `MDC.get("traceId")` 填充 `traceId`）、`BusinessException`、`TraceIdFilter`（`OncePerRequestFilter`，在 `try/finally` 中确保 `MDC.remove("traceId")`）。
  - 在 `campus-domain` 实现 `BaseEntity` 与 `DomainEventPublisher` 接口。
  - 在 `campus-api` 实现 `CampusTradingApplication`、`GlobalExceptionHandler`、`HealthController`，配置 `application.yml`（结构化日志包含 `[%X{traceId}]`、关闭默认 SpringDoc 生产开关按 profile 控制、Actuator 仅暴露 `health,prometheus`）、`application-dev.yml`、`application-prod.yml`。

- [ ] **Step 5: 运行全部单元测试验证通过**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: `BUILD SUCCESS`, 全部测试通过。

- [ ] **Step 6: 提交并推送**
  ```powershell
  git add .gitignore .env.example backend/
  git commit -m "feat(scaffold): initialize multi-module Spring Boot 3 backend with unified API and traceId"
  git push origin main
  ```

---

### Task 2: 容器编排（Dev + 2C2G Prod）、Flyway 全量数据库 Schema 与双 Redis 隔离配置

**Files:**
- Create: `deploy/mysql/my.cnf`
- Create: `deploy/docker-compose.dev.yml`
- Create: `deploy/docker-compose.prod.yml`
- Create: `backend/Dockerfile`
- Create: `backend/campus-api/src/main/resources/db/migration/V1__init_schema.sql`
- Create: `backend/campus-api/src/main/resources/db/migration/V2__seed_reference_data.sql`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/redis/DualRedisProperties.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/redis/DualRedisConfig.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/config/MybatisPlusConfig.java`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/redis/DualRedisConfigTest.java`
- Test: `backend/campus-api/src/test/java/com/campus/trading/api/migration/FlywaySchemaValidationTest.java`

**Interfaces:**
- Consumes: Task 1 Maven modules & `application*.yml`
- Produces:
  - Spring Beans: `@Qualifier("cacheRedisTemplate") StringRedisTemplate`, `@Qualifier("stateRedisTemplate") StringRedisTemplate`
  - MySQL Schema (`V1__init_schema.sql`): `colleges`, `categories`, `pickup_points`, `announcements`, `users`, `items`, `item_images`, `media_uploads`, `orders`, `outbox_events`, `item_comments`, `chat_sessions`, `chat_messages`, `sys_notifications`, `order_reviews`, `reports`, `audit_logs`
  - MyBatis-Plus Interceptor Bean (`PaginationInnerInterceptor(DbType.MYSQL)` + `OptimisticLockerInnerInterceptor`)

- [ ] **Step 1: 编写 `DualRedisConfigTest` 与 `FlywaySchemaValidationTest`（失败测试先行）**
  - `DualRedisConfigTest`（`ApplicationContextRunner`）断言：加载 `DualRedisConfig` 并配置 `app.redis.cache.host=cache-host`、`app.redis.cache.port=6379` 与 `app.redis.state.host=state-host`、`app.redis.state.port=6380` 后，容器内存在两个独立 `StringRedisTemplate` Bean（`cacheRedisTemplate` 与 `stateRedisTemplate`），且底层指向不同的 `RedisConnectionFactory` 与 host/port。
  - `FlywaySchemaValidationTest` 断言：`V1__init_schema.sql` 与 `V2__seed_reference_data.sql` 均存在于 classpath，包含设计文档约定的 17 张核心表与关键唯一索引（`uk_users_student_no`, `uk_users_email`, `uk_chat_item_buyer_seller`, `uk_review_order_reviewer`），且 `V2__seed_reference_data.sql` 不包含任何 `INSERT INTO users` 语句（强校验 Global Constraint 禁止 SQL 硬编码管理员/密码）；若本地 Docker 可用则同时运行 Testcontainers MySQL 8 执行真实 Flyway `migrate()` 验证 DDL 零语法错误。

- [ ] **Step 2: 运行测试确认失败**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: FAIL（`DualRedisConfig` 与迁移脚本尚未存在）

- [ ] **Step 3: 编写 `deploy/mysql/my.cnf`、`docker-compose.dev.yml`、`docker-compose.prod.yml` 与 `backend/Dockerfile`**
  - `my.cnf` 配置 `innodb_buffer_pool_size=256M`、`max_connections=100`、`performance_schema=OFF`、`character-set-server=utf8mb4`、`ngram_token_size=2`。
  - `docker-compose.dev.yml` 编排本机开发所需 `mysql`、`redis-cache`、`redis-state`、`minio` + `minio-init`（自动建公开桶 `campus-items-public` 与私有桶 `campus-evidence-private`）及 `--profile mq` 可选 `rabbitmq`。
  - `docker-compose.prod.yml` 严格按 2C2G 预算配置 `mem_limit`、`cloudflared`（仅内网访问 `campus-backend:8080`，无任何宿主机业务端口映射）与 JVM 启动参数。
  - `backend/Dockerfile` 使用多阶段构建（Temurin 21 JDK 编译 -> 非 root 用户 Temurin 21 JRE Alpine 运行，含 `/actuator/health` `HEALTHCHECK`）。

- [ ] **Step 4: 编写 `V1__init_schema.sql`、`V2__seed_reference_data.sql`、`DualRedisConfig` 与 `MybatisPlusConfig`**
  - `V1__init_schema.sql` 定义全部 17 张表、外键/索引、`items(stock, locked_stock, status, version)` + `FULLTEXT idx_items_ft (title, description) WITH PARSER ngram`、`orders(status, verify_code, confirm_expire_at, meetup_expire_at, cancel_requested_by, cancel_reason, version)`、`outbox_events(status, execute_at)`、`users(token_valid_after)`。
  - `V2__seed_reference_data.sql` 仅初始化默认学院、商品分类与校内自提点字典。
  - `DualRedisConfig` 按 `DualRedisProperties` 分别创建 `cacheRedisConnectionFactory` / `cacheRedisTemplate` 与 `stateRedisConnectionFactory` / `stateRedisTemplate`（并标记 `stateRedisTemplate` 或显式限定注入，杜绝误注入）。
  - 在 `application.yml` 中禁用 Spring Boot 默认单实例 `RedisAutoConfiguration` 冲突并配置 `app.redis.cache` / `app.redis.state` 映射。

- [ ] **Step 5: 验证 Maven 测试与 Docker Compose 语法**
  - Run: `mvn -f backend/pom.xml test`
  - Run: `docker compose -f deploy/docker-compose.dev.yml config --quiet; docker compose -f deploy/docker-compose.prod.yml config --quiet`
  - Expected: Maven `BUILD SUCCESS`，两个 compose 文件校验退出码均为 `0`。

- [ ] **Step 6: 提交并推送**
  ```powershell
  git add deploy/ backend/
  git commit -m "feat(infra): add Docker dev/prod 2C2G configs, Flyway schema, and dual-Redis isolation"
  git push origin main
  ```

---

### Task 3: 安全认证骨架（Spring Security + JWT/Redis 双 Token + Turnstile + 环境变量 Admin 初始化）

**Files:**
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/security/JwtProperties.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/security/JwtTokenProvider.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/user/UserRole.java`, `UserStatus.java`, `UserEntity.java`, `UserMapper.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/reference/CollegeEntity.java`, `CategoryEntity.java`, `PickupPointEntity.java` (+ corresponding Mappers)
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/auth/TurnstileProperties.java`, `TurnstileVerifier.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/auth/AuthProperties.java`, `AuthService.java`, `AdminBootstrapRunner.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/security/AuthenticatedUser.java`, `JwtAuthenticationFilter.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/config/SecurityConfig.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/dto/auth/RegisterRequest.java`, `LoginRequest.java`, `RefreshRequest.java`, `AuthTokenResponse.java`, `UserProfileResponse.java`
- Create: `backend/campus-api/src/main/java/com/campus/trading/api/controller/AuthController.java`, `UserController.java`, `ReferenceController.java`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/security/JwtTokenProviderTest.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/auth/TurnstileVerifierTest.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/auth/AuthServiceTest.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/auth/AdminBootstrapRunnerTest.java`

**Interfaces:**
- Consumes: Task 1 (`Result`, `ErrorCode`, `BusinessException`), Task 2 (`stateRedisTemplate`, `users` / reference tables)
- Produces:
  - `JwtTokenProvider`: `String generateAccessToken(Long userId, String role)`, `ParsedJwt parseAndValidate(String token)` returning `(Long userId, String role, Instant issuedAt, Instant expiresAt)`
  - `TurnstileVerifier`: `void verify(String token, String expectedAction, String remoteIp)` (throws `BusinessException(TURNSTILE_FAILED)` on failure)
  - `AuthService`: `AuthTokens register(...)`, `AuthTokens login(...)`, `AuthTokens refresh(String refreshToken)`, `void logout(Long userId, String refreshToken)`, `boolean isAccessTokenValid(Long userId, Instant issuedAt)`, `UserEntity getActiveUser(Long userId)`
  - `AuthenticatedUser(Long userId, UserRole role)` stored in `SecurityContextHolder`
  - Auth DTOs: `RegisterRequest(studentNo, email, password, nickname, collegeId, major, grade, defaultPickupPointId, turnstileToken)`, `LoginRequest(account, password, turnstileToken)`, `RefreshRequest(refreshToken)`, `AuthTokenResponse(accessToken, refreshToken, expiresInSeconds, user)`
  - REST Endpoints: `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/refresh`, `POST /api/auth/logout`, `GET /api/users/me` (`UserController`), `GET /api/reference/bootstrap` (`ReferenceController`)

- [ ] **Step 1: 编写认证与安全测试（失败测试先行）**
  - `JwtTokenProviderTest`: 生成解析闭环、过期 Token 抛出异常、篡改签名抛出异常。
  - `TurnstileVerifierTest`（Review Focus #3，使用 `MockRestServiceServer`）：
    - `passesWhenSuccessActionAndHostnameMatch()`；
    - `rejectsWhenActionMismatch()`；
    - `rejectsWhenHostnameNotAllowed()`（如 `localhost` 不在生产白名单中）；
    - `failsClosedOnUpstreamTimeoutOr5xx()`。
  - `AuthServiceTest`（Review Focus #2）：
    - 注册时密码经 BCrypt 加密、学号/邮箱重复抛 `CONFLICT`；
    - Refresh Token Rotation：用旧 refreshToken 刷新一次后，再次复用同一旧 refreshToken 抛 `UNAUTHORIZED`；
    - 登出更新 `users.token_valid_after` 并写入 `redis-state`；
    - `isAccessTokenValid` 当 `redis-state` 未命中（返回 `null`）时，**必须回源 `UserMapper`** 读取 `status` 与 `token_valid_after`，拒绝被封禁用户或早于 `token_valid_after` 签发的旧 JWT，并回填 `redis-state`。
  - `AdminBootstrapRunnerTest`: 环境变量齐全时幂等创建 `ADMIN`；已存在时跳过不覆盖密码；环境变量为空时安全跳过。

- [ ] **Step 2: 运行测试确认失败**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: FAIL（认证类尚未实现）

- [ ] **Step 3: 实现 `JwtTokenProvider`、`TurnstileVerifier`、`AuthService`、`AdminBootstrapRunner`**
  - `TurnstileVerifier` 使用 Spring `RestClient`（配置 5 秒连接/读取超时）调用 `https://challenges.cloudflare.com/turnstile/v0/siteverify`，开启时强制 fail-closed 并校验 `success`、`action`、`hostname`。
  - `AuthService` 将 Refresh Token 存放在 `stateRedisTemplate`（键 `auth:refresh:{tokenId}`，TTL 7 天），刷新时原子消费旧键并签发新对；`token_valid_after` 双写 MySQL 与 `stateRedisTemplate`（键 `user:token_valid_after:{userId}`）。
  - `AdminBootstrapRunner` 实现 `ApplicationRunner`，从 `app.bootstrap.admin.*` 读取初始管理员配置，绝不硬编码默认密码。

- [ ] **Step 4: 实现 `SecurityConfig`、`JwtAuthenticationFilter`、`AuthController`、`UserController` 与 `ReferenceController`**
  - `SecurityConfig` 禁用 CSRF/Session（纯无状态 JWT），配置基于 `app.cors.allowed-origins` 的 CORS，放行 `/api/health`、`/api/auth/register`、`/api/auth/login`、`/api/auth/refresh`、`/api/reference/bootstrap`、`GET /api/items/**`，限定 `/api/admin/**` 需 `ADMIN` 角色；自定义 401/403 JSON 响应统一返回 `Result` 格式。
  - `JwtAuthenticationFilter` 解析 `Authorization: Bearer <token>`，调用 `AuthService.isAccessTokenValid(userId, issuedAt)` 后写入 `SecurityContextHolder`。

- [ ] **Step 5: 运行全部单元测试验证通过**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: `BUILD SUCCESS`, 全部测试通过。

- [ ] **Step 6: 提交并推送**
  ```powershell
  git add backend/
  git commit -m "feat(auth): add Spring Security JWT+Redis dual-token auth, Turnstile verifier, and env admin bootstrap"
  git push origin main
  ```

---

### Task 4: 高并发基础设施原语（Lua 分布式锁、滑动窗口限流、幂等令牌、DFA 敏感词、R2 双桶 StorageService）

**Files:**
- Create: `backend/campus-common/src/main/resources/lua/unlock.lua`, `sliding_window_rate_limit.lua`, `consume_idempotency_token.lua`
- Create: `backend/campus-common/src/main/resources/sensitive-words.txt`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/lock/RedisLuaDistributedLock.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/ratelimit/RateLimitKeyType.java`, `RateLimit.java`, `RateLimitAspect.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/idempotent/Idempotent.java`, `IdempotencyTokenService.java`, `IdempotentAspect.java`
- Create: `backend/campus-common/src/main/java/com/campus/trading/common/sensitive/DfaSensitiveWordFilter.java`
- Create: `backend/campus-domain/src/main/java/com/campus/trading/domain/storage/StorageBucketType.java`, `StorageProperties.java`, `PresignedUploadResult.java`, `StorageService.java`, `S3StorageService.java`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/lock/RedisLuaDistributedLockTest.java`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/ratelimit/RateLimitAspectTest.java`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/idempotent/IdempotentAspectTest.java`
- Test: `backend/campus-common/src/test/java/com/campus/trading/common/sensitive/DfaSensitiveWordFilterTest.java`
- Test: `backend/campus-domain/src/test/java/com/campus/trading/domain/storage/S3StorageServiceTest.java`

**Interfaces:**
- Consumes: Task 1 (`ErrorCode`, `BusinessException`), Task 2 (`stateRedisTemplate`)
- Produces:
  - `RedisLuaDistributedLock`: `Optional<String> tryLock(String key, Duration ttl)`, `boolean unlock(String key, String ownerToken)`
  - `@RateLimit(prefix, keyType, windowSeconds, maxRequests)` + `RateLimitAspect`
  - `@Idempotent(headerName = "Idempotency-Key")` + `IdempotencyTokenService.issueToken(Long userId)`
  - `DfaSensitiveWordFilter`: `boolean containsSensitiveWord(String text)`, `String mask(String text)`
  - `StorageService`: `PresignedUploadResult generatePresignedPut(StorageBucketType bucket, Long ownerUserId, String contentType, long contentLength)` (文件扩展名严格由校验后的 `contentType` 推导，禁止接收外部扩展名防路径穿越), `String generatePresignedGet(StorageBucketType bucket, String objectKey, Duration ttl)`, `void deleteObject(StorageBucketType bucket, String objectKey)`, `String buildPublicUrl(String objectKey)`

- [ ] **Step 1: 编写 5 个原语测试类（失败测试先行）**
  - `RedisLuaDistributedLockTest`: 校验加锁成功返回非空 UUID 令牌、被占用返回 `Optional.empty()`、解锁执行 Lua 脚本且令牌不匹配返回 `false`。
  - `RateLimitAspectTest`: 窗口内请求放行，超限时抛 `BusinessException(ErrorCode.RATE_LIMITED)`。
  - `IdempotentAspectTest`: 首次携带有效 `Idempotency-Key` 放行，二次重放抛 `BusinessException(ErrorCode.IDEMPOTENT_REPLAY)`，缺失请求头抛 `BAD_REQUEST`。
  - `DfaSensitiveWordFilterTest`: 命中完整敏感词、命中夹杂空格/符号变形的敏感词（如 `刷*单`）、正常商品描述（如 `"九成新高等数学教材"`）不被误杀。
  - `S3StorageServiceTest`（Review Focus #4）：
    - 拒绝 `image/svg+xml`、`text/html` 等非白名单 MIME；
    - 拒绝 `contentLength <= 0` 或 `> 5_242_880`（5MB）；
    - 验证公开桶生成 `items/{userId}/...` 前缀、私有桶生成 `reports/{userId}/...` 前缀；
    - 拒绝向 `PUBLIC_ITEMS` 桶调用私有下载或非法路径穿越 key（包含 `..`）。

- [ ] **Step 2: 运行测试确认失败**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: FAIL（上述类尚未实现）

- [ ] **Step 3: 编写 Lua 脚本与 `campus-common` 四大并发/安全原语**
  - 所有锁、限流、幂等均严格注入 `@Qualifier("stateRedisTemplate")`。
  - `unlock.lua` 原子比较 `ARGV[1]` 与当前值相等才 `DEL`；`sliding_window_rate_limit.lua` 基于 ZSet 移除窗口外成员后计数并插入当前时间戳 + `PEXPIRE`；`consume_idempotency_token.lua` 校验归属 `userId` 并原子 `DEL`。
  - `DfaSensitiveWordFilter` 构建内存前缀树并在匹配时跳过常见分隔/干扰符号（标点、空白、零宽字符）。

- [ ] **Step 4: 实现 `S3StorageService`（AWS SDK v2 对接 Cloudflare R2 & 本地 MinIO）**
  - 支持自定义 `endpoint`、`region`（R2 为 `auto`）、`pathStyleAccessEnabled`（本地 MinIO 设为 `true`），分别读取 `publicBucket`（`campus-items-public`）与 `privateBucket`（`campus-evidence-private`）。
  - 预签名 PUT 固定锁定 `Content-Type`、`Content-Length` 与 5 分钟过期时间，并在调用 SDK 前严格执行白名单与大小校验。

- [ ] **Step 5: 运行全部单元测试验证通过**
  - Run: `mvn -f backend/pom.xml test`
  - Expected: `BUILD SUCCESS`, 全部测试通过。

- [ ] **Step 6: 提交并推送**
  ```powershell
  git add backend/
  git commit -m "feat(common): add Redis Lua lock/rate-limit/idempotency, DFA filter, and dual-bucket R2 StorageService"
  git push origin main
  ```

---

### Task 5: 前端 Vue 3 + TypeScript + Cloudflare Workers Static Assets 骨架与 CI 流水线

**Files:**
- Create: `frontend/package.json`, `frontend/tsconfig.json`, `frontend/vite.config.ts`, `frontend/vitest.config.ts`, `frontend/wrangler.jsonc`, `frontend/index.html`, `frontend/public/_headers`
- Create: `frontend/.env.example`
- Create: `frontend/src/main.ts`, `frontend/src/App.vue`, `frontend/src/style.css`
- Create: `frontend/src/api/http.ts`, `frontend/src/api/auth.ts`, `frontend/src/api/reference.ts`
- Create: `frontend/src/stores/auth.ts`
- Create: `frontend/src/router/index.ts`
- Create: `frontend/src/layouts/MainLayout.vue`
- Create: `frontend/src/views/HomeView.vue`, `LoginView.vue`, `RegisterView.vue`, `ProfileView.vue`
- Create: `.github/workflows/ci.yml`
- Test: `frontend/src/api/__tests__/http.spec.ts`

**Interfaces:**
- Consumes: Task 3 REST APIs (`POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/refresh`, `POST /api/auth/logout`, `GET /api/users/me`, `GET /api/reference/bootstrap`)
- Produces:
  - `http` Axios client with automatic `Authorization: Bearer` header injection and single-flight 401 refresh queue
  - `useAuthStore` Pinia store (`user`, `isAuthenticated`, `isAdmin`, `login`, `register`, `logout`, `loadProfile`)
  - Cloudflare Workers Static Assets deployment config (`frontend/wrangler.jsonc`) & GitHub Actions CI (`.github/workflows/ci.yml`)

- [ ] **Step 1: 初始化 `frontend/` 工程配置并安装依赖**
  - 创建 `package.json`（`vue@^3.5`, `vue-router@^4.5`, `pinia@^2.3`, `element-plus@^2.9`, `axios@^1.8`, `vite@^6`, `typescript@^5.7`, `vue-tsc`, `vitest@^3`）、`tsconfig.json`、`vite.config.ts`（本地 `/api` 代理到 `http://localhost:8080`）、`wrangler.jsonc`（`assets: { directory: "./dist", not_found_handling: "single-page-application" }`）、`public/_headers`。
  - Run: `npm --prefix frontend install`

- [ ] **Step 2: 编写 `frontend/src/api/__tests__/http.spec.ts`（失败测试先行 — Review Focus #5）**
  - 断言：当 3 个业务请求同时收到 HTTP `401`（过期 Access Token）时，拦截器仅发起 **1 次** `POST /api/auth/refresh`，刷新成功后自动使用新 Access Token 重放全部 3 个原请求并返回成功数据；若刷新本身失败则清空登录态。

- [ ] **Step 3: 运行前端测试确认失败**
  - Run: `npm --prefix frontend test`
  - Expected: FAIL（`http.ts` 尚未实现）

- [ ] **Step 4: 实现 `http.ts`、`auth.ts`、`reference.ts`、`useAuthStore`、路由守卫与基础页面视图**
  - `http.ts` 实现 single-flight `refreshPromise` 锁与待重试队列，跳过 `/api/auth/refresh` 自身避免死循环。
  - `MainLayout.vue` 提供简洁校园风格的顶部导航（Logo、闲置市场、发布入口占位、站内通知铃铛占位、登录/个人中心菜单）。
  - `HomeView.vue` 加载 `/api/reference/bootstrap` 展示学院、分类与校内自提点筛选骨架；`LoginView.vue` 与 `RegisterView.vue` 完成表单校验并对接真实后端认证接口（预留 Turnstile widget 挂载位，按 `VITE_TURNSTILE_SITE_KEY` 存在与否动态启用）；`ProfileView.vue` 展示 `/api/users/me` 个人信息与登出操作。

- [ ] **Step 5: 编写 `.github/workflows/ci.yml`**
  - 配置两个并行 Job：`backend-test`（JDK 21 + `mvn -f backend/pom.xml test`）与 `frontend-build`（Node 24 + `npm ci`, `npm run type-check`, `npm test`, `npm run build`），以及 `main` 分支的 Docker 镜像构建验证。

- [ ] **Step 6: 运行前端类型检查、测试与生产构建验证**
  - Run: `npm --prefix frontend run type-check; npm --prefix frontend test; npm --prefix frontend run build`
  - Run: `mvn -f backend/pom.xml test`
  - Expected: 前端类型检查、Vitest 单测、Vite 构建及后端 Maven 测试全部通过。

- [ ] **Step 7: 提交并推送**
  ```powershell
  git add frontend/ .github/
  git commit -m "feat(frontend): scaffold Vue 3 + Workers Static Assets app with single-flight auth and CI workflow"
  git push origin main
  ```
