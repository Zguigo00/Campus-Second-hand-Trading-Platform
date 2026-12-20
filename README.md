# 校园二手交易平台（Campus Second-hand Trading Platform）

[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4.5-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![Vue](https://img.shields.io/badge/Vue-3.5-4FC08D.svg)](https://vuejs.org/)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1.svg)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7.4-DC382D.svg)](https://redis.io/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

面向高校场景的**前后端分离校园二手闲置交易平台**。平台采用**线上锁单、校内线下面交验货结算**模式（无站内资金托管与支付风险），围绕高并发防超卖、缓存一致性、可靠延迟任务、实时消息与低成本安全上云进行完整工程落地。

---

## 界面预览

### 校园闲置广场

![校园闲置广场](./docs/images/home-preview.png)

### 商品详情与线下锁单

![商品详情页](./docs/images/item-detail-preview.png)

---

## 系统架构

生产环境采用 **Cloudflare 边缘托管 + 2C2G 容器化后端 + 零业务端口暴露** 混合架构：

```mermaid
flowchart LR
    User["浏览器 / 移动端"] -->|HTTPS| CFWorkers["Cloudflare Workers\nVue 3 静态前端 SPA"]
    User -->|预签名直传 / 图片访问| CFR2["Cloudflare R2\n公开商品图桶 + 私有凭证桶"]
    User -->|HTTPS / WSS API| CFTunnel["Cloudflare Tunnel\n(零公网业务端口)"]

    subgraph ECS["Linux 服务器 (Docker Internal Network)"]
        CFTunnel --> Cloudflared["cloudflared"]
        Cloudflared --> Backend["Spring Boot 3 API\n(campus-api / JVM 448m)"]
        Backend --> MySQL["MySQL 8.0\n(Flyway + ngram 全文索引)"]
        Backend --> RedisCache["redis-cache\n(allkeys-lru 缓存/热榜)"]
        Backend --> RedisState["redis-state\n(noeviction + AOF 锁/状态)"]
    end
```

---

## 核心工程亮点

- **三层零超卖并发控制**
  - **接口防重**：`@Idempotent` 注解 + 一次性幂等令牌（Redis Lua 脚本原子消费）。
  - **分布式互斥**：Redis Lua 分布式锁（随机 Token 校验防误删；缓存节点异常时降级至数据库 CAS 不阻断业务）。
  - **数据库兜底**：MySQL 条件更新 + `@Version` 乐观锁原子扣减（`stock >= quantity`），并发场景严格保证库存零超卖。
- **Transactional Outbox + Redis ZSet 延迟队列**
  - 下单/接单与超时事件同事务写入 `outbox_events`，由中继任务可靠投递至 `redis-state` 延迟队列，并配备数据库扫描兜底。
  - 自动处理 **24 小时卖家未接单关闭（扣 1 分信用）** 与 **7 天面交保护期超时释放库存**。
- **双 Redis 实例物理隔离**
  - `redis-cache`（`allkeys-lru`、无持久化）：专职商品详情缓存、热门榜单 ZSet 与浏览量增量 Hash。
  - `redis-state`（`noeviction` + AOF）：专职分布式锁、幂等令牌、滑动窗口限流、Refresh Token 与用户封禁状态，避免热缓存逐出关键状态。
- **缓存高可用与浏览量异步回写**
  - 商品详情支持空值防穿透、互斥锁防击穿、随机 TTL 防雪崩与写后延迟双删。
  - 商品浏览量先累计到 Redis Hash，再由定时任务通过 Lua 脚本原子 `HGETALL + DEL` 批量刷写回 MySQL。
- **对象存储预签名直传与双桶隔离**
  - 集成 S3 协议（生产对接 Cloudflare R2，本地兼容 MinIO），客户端直传减轻服务器带宽压力。
  - 公开商品图桶与私有举报凭证桶隔离，后端校验对象归属后绑定，定时清理过期未绑定孤儿对象；举报凭证仅对管理员签发 5 分钟临时访问 URL。
- **实时通信与全链路治理**
  - JWT + Refresh Token 轮换 + `token_valid_after` 强制失效机制，结合 Cloudflare Turnstile 人机验证与 `@RateLimit` 限流。
  - 基于 Spring WebSocket / STOMP 实现实时私聊与站内通知推送（服务端统一派发，禁止客户端直接 `SEND` 伪造消息）。
  - 内置 DFA 敏感词过滤、`@AdminAudit` AOP 管理员审计日志，以及封禁用户时的订单/商品事务级联处理。

---

## 功能模块

| 模块 | 核心功能 |
| --- | --- |
| **用户与认证** | 学号/邮箱注册与登录、JWT 双 Token 刷新、个人主页信用分与好评率统计、Turnstile 人机校验 |
| **闲置广场与商品** | 极简发布（标题/标价/分类必填，描述/图片/面交地点均可选）、关键词全文搜索（ngram）、分类/成色/价格区间筛选、热门关注榜单、上下架与编辑 |
| **线下锁单交易** | 幂等预订锁单 → 卖家接单/拒单 → 买卖双方任意一方确认面交完成，支持待接单取消与面交期协商取消 |
| **互动与评价** | 商品详情二级公开留言问答、买卖双方实时私聊（STOMP WebSocket）、站内实时通知中心、成交后双向评分与信用分联动 |
| **安全与管理后台** | 商品/订单/用户举报（支持私有截图凭证）、分类与公告管理、强制下架/纠纷取消/可逆封禁、操作审计日志 |

---

## 技术栈

| 层次 | 技术选型 |
| --- | --- |
| **后端** | Java 21、Spring Boot 3.4.5、Spring Security、Spring WebSocket (STOMP)、MyBatis-Plus 3.5.9、Flyway、Springdoc OpenAPI |
| **数据与中间件** | MySQL 8.0、Redis 7.4（双实例隔离）、AWS SDK v2 (S3 / Cloudflare R2 / MinIO) |
| **前端** | Vue 3.5、TypeScript 5.8、Vite 6、Element Plus 2.9、Pinia、Vue Router、Axios、`@stomp/stompjs` |
| **测试与压测** | JUnit 5、Mockito、Spring MockMvc、Testcontainers（MySQL 8 + 双 Redis 7）、Vitest、Apache JMeter |
| **部署与 CI/CD** | Docker / Docker Compose、GitHub Actions + GHCR、Cloudflare Workers / R2 / Tunnel / Turnstile |

---

## 目录结构

```text
.
├── backend/
│   ├── campus-common/      # 统一响应、异常、JWT、分布式锁、限流、幂等、DFA 敏感词、TraceId
│   ├── campus-domain/      # 领域实体、Mapper、核心业务服务、缓存/Outbox/超时调度
│   ├── campus-api/         # REST Controller、WebSocket、安全配置、Flyway V1–V4 迁移、集成测试
│   ├── Dockerfile          # 多阶段构建后端运行镜像
│   └── pom.xml             # Maven 多模块父工程
├── frontend/               # Vue 3 + TypeScript + Element Plus 前端工程
├── deploy/
│   ├── docker-compose.dev.yml   # 本地开发中间件（MySQL + 双 Redis + MinIO）
│   ├── docker-compose.prod.yml  # 生产容器编排（含资源限额与 cloudflared）
│   └── mysql/my.cnf             # 适配小内存环境的 MySQL 调优配置
├── docs/images/            # README 界面预览截图
├── perf/                   # JMeter 缓存压测与 50 并发零超卖压测脚本及手册
├── .github/workflows/ci.yml # 自动测试、前端构建与 GHCR 镜像推送流水线
├── .env.example            # 环境变量配置模板
└── LICENSE                 # MIT 开源协议
```

---

## 快速开始（本地开发）

### 1. 环境要求

- JDK 21+ & Maven 3.9+
- Node.js 20+ & npm
- Docker & Docker Compose

### 2. 配置环境变量并启动本地中间件

```bash
cp .env.example .env
docker compose -f deploy/docker-compose.dev.yml up -d
```

该命令会启动本地 `MySQL 8.0`（3306）、`redis-cache`（6379）、`redis-state`（6380）以及兼容 S3 协议的 `MinIO`（9000 / 控制台 9001），并自动初始化公开与私有两个存储桶。

### 3. 启动后端服务

```bash
mvn -f backend/pom.xml -pl campus-api spring-boot:run
```

- 启动时 Flyway 会自动执行 `V1`～`V4` 数据库结构与基础分类/公告迁移。
- 健康检查：`http://localhost:8080/api/health`
- OpenAPI 文档：`http://localhost:8080/swagger-ui.html`（仅 `dev` 环境开启）

### 4. 启动前端开发服务器

```bash
npm --prefix frontend install
npm --prefix frontend run dev
```

默认访问地址：`http://localhost:5173`。

---

## 测试与压测

### 后端单元测试与并发集成测试

```bash
mvn -f backend/pom.xml test -B
```

- 启动 Docker 后会自动运行基于 **Testcontainers（MySQL 8.0 + 双 Redis 7.4）** 的真实数据库迁移校验与 50 线程并发抢单零超卖集成测试。

### 前端类型检查与单元测试

```bash
npm --prefix frontend run type-check
npm --prefix frontend test
npm --prefix frontend run build
```

### JMeter 压测脚本

详见 [perf/README.md](./perf/README.md)，提供商品详情缓存压测与 50 并发孤品零超卖压测脚本。

---

## 生产部署概览

1. **CI 构建镜像**：推送代码至 `main` 分支后，[.github/workflows/ci.yml](./.github/workflows/ci.yml) 自动执行全量前后端测试并将后端镜像推送至 GHCR。
2. **服务器启动后端栈**：参考 [.env.example](./.env.example) 在服务器上配置真实生产 `.env`（包含强密码、JWT 密钥、R2 凭证、Turnstile 密钥与 `CLOUDFLARE_TUNNEL_TOKEN`），使用 `deploy/docker-compose.prod.yml` 拉取镜像并启动：
   ```bash
   docker compose -f docker-compose.prod.yml pull
   docker compose -f docker-compose.prod.yml up -d
   ```
3. **边缘发布前端**：注入 `VITE_API_BASE_URL` 与 `VITE_TURNSTILE_SITE_KEY` 执行 `npm --prefix frontend run build`，将 `frontend/dist` 发布至 Cloudflare Workers Static Assets / Pages。

---

## 开源协议

本项目基于 [MIT License](./LICENSE) 开源，可自由使用、修改与分发。
