# 学院二手交易平台（Campus Second-hand Trading Platform）系统设计文档

- **日期**：2026-12-19
- **状态**：已确认（Approved）
- **定位**：基于主流 Java 后端工程栈构建的真实可上线学院二手交易平台（可部署于 2C2G 香港 ECS + Cloudflare）

---

## 1. 项目意图与核心目标（Intent & Why）

本项目旨在按规范的 **Java 后端工程实践**，构建并上线一个真实可用的高校学院二手闲置交易平台。技术选型围绕企业级 Java 后端求职常见核心栈展开，同时严格适配用户已购置的阿里云香港 2C2G ECS 与 Cloudflare 资源（自有域名 + R2）。

### 1.1 目标（Goals）
- 跑通贴合校内实际的二手交易闭环：学院身份认证 → 商品标价发布与多维检索 → 孤品防超卖锁单 → 卖家接单确认 → 校内自提点线下当面验货交易与核销 → 实时私聊、站内通知与信用互评 → 举报与管理员治理。
- 落地全套主流 Java 后端技术栈：`Java 21 + Spring Boot 3.4 + Maven 多模块 + MyBatis-Plus + Flyway + MySQL 8 + Redis 7（缓存与状态双实例隔离、Lua 分布式锁、滑动窗口限流、ZSet 延迟队列）+ Transactional Outbox 本地消息表 + WebSocket(STOMP) + AWS S3 SDK(对接 Cloudflare R2 双桶预签名直传/受控访问) + Cloudflare Turnstile`。
- 在 **2C2G 低内存环境**下长期稳定运行，静态资源与图片流量完全由 Cloudflare 承接，最大程度保护按流量计费的 ECS 带宽。
- 配套单元测试、Testcontainers 并发抢单集成测试与 JMeter 压测脚本，确保系统在高并发读与并发抢单场景下行为可验证。

### 1.2 非目标（Non-Goals）
- **不做网站内支付与资金流转（用户明确要求）**：商品仅支持标价展示，**不接入在线支付、也不做站内模拟支付**；资金结算完全由买卖双方在校内自提点面交验货时线下完成。
- **不做快递物流追踪与复杂营销体系**（如优惠券、拼团、分销、多商户结算）。
- **不做对外开放的一键演示账号/沙箱重置机制**：按真实生产系统标准运行，访客走正常注册登录，管理员账号严格通过服务器环境变量初始化。
- **不拆分 Spring Cloud 微服务集群**：单机 2C2G 强拆微服务无法稳定上线，单体多模块分层更契合硬件边界。
- **线上 2C2G 环境不常驻 Elasticsearch 与独立 RabbitMQ 进程**：避免内存超限导致频繁 OOM（消息发布层做好接口抽象，本地开发环境支持通过 Docker Profile 切换 RabbitMQ）。

### 1.3 反目标（Anti-Goals — 出现即视为失败）
- 沦为缺乏并发与状态一致性保护的脆弱 CRUD 系统。
- 线上 2C2G 容器频繁 OOM 重启，或把前端静态文件/用户大图直接经由 ECS 按流量带宽传输造成意外高额账单。
- 出现明显安全与一致性缺陷：越权修改/下架他人商品或操作他人订单、重复提交产生脏订单、孤品一物多卖、密钥或管理员密码硬编码进 Git/Flyway、Turnstile 服务端漏校验 `action` 或 `hostname`。

---

## 2. 环境与平台约束（Constraints）

### 2.1 线上生产资源（用户已就位）
- **云服务器**：阿里云中国香港 ECS（`ecs.e-c1m1.large`），`2 vCPU / 2 GiB RAM / 40 GiB ESSD`，`Ubuntu 22.04 64位`。
  - **关键计费约束**：按量付费 + **按使用流量计费**（已提醒用户调低峰值带宽并开启费用告警）。架构必须保证所有静态页面、商品图片全部走 Cloudflare，ECS 仅传输轻量 JSON/WebSocket 报文，且安全组不向公网暴露 80/443/8080/3306/6379 业务端口。
  - **关键内存约束**：物理内存仅 2 GiB，必须配置 2 GiB 系统 Swap（`vm.swappiness=10`），对所有容器显式配置 `mem_limit` 及 JVM / MySQL / Redis 内存上限，且**禁止在 ECS 本机执行 Maven/Node 编译**（由 GitHub Actions 构建镜像推送至 GHCR，ECS 仅拉取运行）。
- **Cloudflare 侧**：用户已拥有绑定在 Cloudflare 的自有域名，且已开通 **Cloudflare R2** 对象存储。

### 2.2 本地开发环境（已核实）
- Windows 11，已安装 `JDK 21.0.8 LTS`、`Apache Maven 3.9.4`、`Docker 29.7.2`、`Node.js v24.14.0`。

---

## 3. 备选架构方案对比（Approaches）

在敲定最终路线前，我们对比了以下可行方案并主动排除了不符合约束的路线：

| 方案 | 核心架构 | 优点 | 代价与取舍 | 结论 |
| :--- | :--- | :--- | :--- | :--- |
| **方案 1（选定）** | **ECS 本机 MySQL 8 + Redis 7 + Spring Boot 3 单体多模块（Outbox + Redis ZSet 延迟关单）+ Cloudflare（Workers Static Assets + R2 + Tunnel + Turnstile）** | 本机原版 MySQL InnoDB 延迟极低、压测数据好、面试官对 InnoDB 索引/锁/MVCC 追问完全原生匹配；2C2G 总内存控制在 ~1.3GB 稳跑无 OOM；Cloudflare 吃掉全部静态与图片流量 | 线上 2C2G 不常驻独立 RabbitMQ 进程（通过事件发布抽象，本地 Docker Profile 支持 RabbitMQ 演示） | **✅ 选定** |
| **方案 2** | ECS 跑 Spring Boot + Redis（Redisson）+ RabbitMQ，MySQL 外置到免费云库 TiDB Cloud | 线上可直接运行 RabbitMQ 延迟交换机与 Redisson | 跨公网连外部云库增加几十毫秒/次 SQL 往返延迟，严重拖累事务吞吐与压测 QPS；TiDB 底层与原版 MySQL InnoDB 行为存在差异 | ❌ 未选 |
| **已排除：纯 Cloudflare Workers 全栈** | Workers (TS) + D1 + R2 | 零服务器运维、全免费 | 非 Java 技术栈，完全背离 Java 后端求职目标 | ❌ 排除 |
| **已排除：Spring Cloud 微服务全家桶** | Nacos + Gateway + 多业务微服务 + Seata + MQ + ES | 简历名词多 | 2C2G 内存完全无法承载，无法真实部署，面试深挖极易露馅 | ❌ 排除 |

---

## 4. 系统总体架构与部署拓扑

### 4.1 流量与部署架构

```text
                        [ 用户浏览器 (PC / 移动端) ]
                           /         |          \
        1. 页面静态资源    /          |           \  3. 商品图片直传(PUT) / 浏览(GET)
                         v           |            v
    +---------------------------+    |    +-------------------------------+
    | Cloudflare Workers        |    |    | Cloudflare R2                 |
    | Static Assets             |    |    | (自定义子域 img.<domain>)     |
    | (https://<domain>)        |    |    | CDN 缓存分发 · 0 ECS 流量     |
    +---------------------------+    |    +-------------------------------+
                                     |
                   2. REST API / WS  | (https://api.<domain>)
                                     v
                     +-------------------------------+
                     | Cloudflare WAF + DNS + TLS    |
                     | (Turnstile 边缘/服务端双校验) |
                     +---------------+---------------+
                                     | Cloudflare Tunnel (加密出站隧道)
                                     | ECS 安全组零暴露业务端口
        +----------------------------v--------------------------------+
        | 阿里云香港 ECS (2C2G Ubuntu 22.04 + 2GB Swap)               |
        | Docker Compose (内部隔离桥接网络)                           |
        |                                                             |
        |  [cloudflared] ---> [campus-backend :8080] (Spring Boot 3)       |
        |                       |             |            \               |
        |                       v             v             \ S3 API (签名) |
        |                 [MySQL 8.0]  [Redis Cache/State]   `-> R2 双桶   |
        +-------------------------------------------------------------+
```

### 4.2 域名规划（*我方默认建议，实施前由用户确认具体根域名*）
- **前端主站**：`https://<domain>`（Cloudflare Workers Static Assets 托管 Vue 3 SPA，配置 SPA fallback 与安全响应头）
- **后端 API & WebSocket**：`https://api.<domain>`（Cloudflare Tunnel 指向 ECS 内 `campus-backend:8080`，后端严格配置 CORS 仅允许 `https://<domain>` 及本地开发源）
- **商品图片分发**：`https://img.<domain>`（绑定至 Cloudflare R2 存储桶自定义域名，开启浏览器缓存）

### 4.3 2C2G 内存预算与容器硬约束（*我方工程决策*）

| 组件 | Docker `mem_limit` | 关键调优参数 | 预估常驻占用 |
| :--- | :--- | :--- | :--- |
| Ubuntu OS + Docker | — | 配置 `2GB Swap`，`vm.swappiness=10` | ~260 MB |
| `cloudflared` | `128m` | 单隧道连接 `campus-backend:8080` | ~30–50 MB |
| `campus-backend` | `700m` | `-Xms256m -Xmx448m -XX:MaxMetaspaceSize=160m -XX:+UseG1GC -XX:+UseContainerSupport` | ~450–620 MB |
| `mysql:8.0` | `600m` | `innodb_buffer_pool_size=256M`, `max_connections=100`, `performance_schema=OFF` | ~380–520 MB |
| `redis-cache` (`redis:7-alpine`) | `100m` | `--maxmemory 64mb --maxmemory-policy allkeys-lru --save ""`（纯缓存，允许淘汰） | ~30–75 MB |
| `redis-state` (`redis:7-alpine`) | `100m` | `--maxmemory 64mb --maxmemory-policy noeviction --appendonly yes`（关键状态，禁止静默驱逐） | ~30–75 MB |
| **合计** | **1628m 硬上限** | 留足系统页缓存与 2GB Swap 突发缓冲 | **~1.18–1.60 GB** |

> **工程决策说明（Redis 缓存与状态隔离）**：避免单实例 `allkeys-lru` 在热点商品压测或内存吃紧时静默驱逐 JWT 失效时间戳、分布式锁、幂等 Token 或延迟队列键。将原本 200MB 预算拆分为两个轻量 Redis 容器（`redis-cache` 承接商品详情/空值占位/浏览计数/榜单；`redis-state` 承接双 Token 撤销、分布式锁、限流、幂等与 ZSet 延迟队列），同时在 MySQL `users` 表持久化 `token_valid_after` 作为认证状态的最终真源（`redis-state` 未命中时回源重建）。

---

## 5. 业务域设计与核心后端亮点

### 5.1 学院身份与认证安全域（Auth & User）
- **用户角色**：
  - `STUDENT`（默认）：可同时作为买家与卖家发布商品、抢单交易、留言私聊、评价与举报。
  - `ADMIN`：学院管理员，拥有举报审核、强制下架违规商品、管理分类/校内自提点/公告、封禁违规账号及查看审计日志权限。
- **注册、登录与管理员初始化机制（纯净生产模式）**：
  - 字段包含：学号（唯一）、学院、专业/年级、邮箱、昵称、密码（BCrypt 加密）、常用校内自提点、信用分（初始 `100`）。
  - 注册/登录支持 **Cloudflare Turnstile** 服务端校验（严格验证 `success === true`、对应 `action` 如 `register`/`login`、以及部署环境专属的 `hostname` 白名单，生产环境白名单严禁包含 `localhost`）。
  - 邮箱验证码注册采用可配置开关（`app.auth.email-verify-enabled`）：配置 SMTP 后发送真实验证码邮件；未配置 SMTP 时可关闭强校验以便快速注册使用。
  - **管理员账号安全初始化**：生产环境严禁在 Flyway SQL 或 Git 中硬编码管理员密码，也**不提供公开的一键登录演示按钮**；首个 `ADMIN` 账号在应用启动时通过服务端环境变量（`APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` 等）幂等创建（已存在则跳过）。本地开发可通过独立 `dev` Spring Profile 加载开发测试种子数据。
- **双 Token 鉴权（JWT + Redis）**：
  - `Access Token`（短效 30 分钟，无状态 JWT，含 `userId`/`role`/`iat`）+ `Refresh Token`（长效 7 天，存 `redis-state`，支持 Refresh Rotation 防盗用）。
  - 登出、修改密码或管理员封禁账号时，删除对应 Refresh Token 并在 MySQL `users.token_valid_after` 与 `redis-state` 同步写入失效时间戳，实现 **JWT 立即失效 / 强制踢下线**。

### 5.2 闲置商品、图片直传与检索缓存域（Item & Discovery）
- **商品核心属性**：标题、详细描述、售价（`DECIMAL(10,2)`）、原价、成色枚举（`BRAND_NEW` / `LIKE_NEW` / `GOOD` / `FAIR`）、分类、所属学院、校内自提点、图片 Key 列表（1–9 张）、可售库存 `stock`（默认 `1`，支持 `>=1`）、锁定中库存 `locked_stock`（初始 `0`，记录进行中订单占用的件数）、浏览量、乐观锁版本号 `version`。
- **商品状态机与多件库存规则（*我方工程决策*）**：
  - `ON_SALE`（在售）↔ `OFF_SHELF`（卖家主动下架）
  - 当下单扣减后 `stock == 0` 且 `locked_stock > 0` 时，商品置为 `LOCKED`（全部库存已锁单）。
  - 订单完成扣减 `locked_stock`：仅当 `stock == 0 && locked_stock == 0` 时商品才进入终态 `SOLD`；若仍有剩余可售库存则保持原状态（`ON_SALE` 或 `OFF_SHELF`）。
  - 订单取消归还库存（`locked_stock - qty`、`stock + qty`）：仅当商品当前状态为 `LOCKED` 时恢复为 `ON_SALE`；若卖家已主动 `OFF_SHELF` 或管理员已 `REMOVED`，则仅回补库存数字、不自动重新上架。
  - **存在在途订单（`locked_stock > 0`）时的卖家编辑约束**：允许卖家将剩余库存 `OFF_SHELF` 停止接新单或调增剩余 `stock`，但禁止修改标题、售价、成色、自提点或删除商品，防止对已锁单买家“中途改价/货不对板”。
  - 任意非终态 → `REMOVED`（管理员审核违规下架，联动取消所有未完成订单、回补对方状态并发送系统通知）。
- **Cloudflare R2 双桶权限模型与预签名直传闭环（*我方工程决策*）**：
  1. **双桶隔离**：在 Cloudflare R2（本地 MinIO 同构）建立两个存储桶——公开读桶 `campus-items-public`（绑定 `https://img.<domain>`，仅存商品展示图与头像，CDN 长期缓存）与私有桶 `campus-evidence-private`（不对外公开，存举报凭证截图，仅对举报人与 `ADMIN` 按需签发 5 分钟有效的 Presigned GET URL 查看，保护私聊/学号等隐私）。
  2. **直传流程**：已登录用户申请上传凭证时提交业务用途（`ITEM_IMAGE` / `REPORT_EVIDENCE`）、MIME 白名单（`image/jpeg`、`image/png`、`image/webp`）与大小（上限 `5MB`）。后端通过 AWS SDK v2 S3 Presigner 生成 **5 分钟有效期**、锁定 `Content-Type` 与 `Content-Length`、前缀固定为 `items/{userId}/{yyyyMM}/{uuid}.{ext}` 或 `reports/{userId}/{yyyyMM}/{uuid}.{ext}` 的预签名 PUT URL，并在表/缓存登记临时上传记录。
  3. 前端浏览器直接向 R2 PUT 上传（**零 ECS 带宽消耗**），提交商品或举报时后端校验 Key 归属当前用户并标记为已绑定；定时任务清理超 24 小时未绑定的孤儿对象。
  4. 代码抽象 `StorageService` 接口支持公开/私有双桶与预签名 PUT/GET，生产对接 Cloudflare R2，本地 `docker-compose` 对接 MinIO，零业务代码差异。
- **高并发读优化与缓存三大问题防护**：
  - 商品详情采用 **Cache-Aside**（Redis 缓存 TTL 30 分钟 + 0–5 分钟随机抖动防**缓存雪崩**）。
  - 查询不存在的商品 ID 时写入短效空值占位（TTL 2 分钟）防**缓存穿透**。
  - 热点商品缓存失效时，使用 Redis 分布式互斥锁（`SET NX PX`）确保同一时刻仅单线程回源查库重建缓存，其余线程短暂重试，防**缓存击穿**。
  - 商品更新/下架/状态变更时，在数据库事务提交后执行删除缓存（事务 `TransactionSynchronization.afterCommit` 触发，避免脏回写）。
  - 浏览量写入 Redis 计数器与 ZSet 榜单，定时任务批量刷回 MySQL，避免高频 `UPDATE` 锁行竞争。
- **检索与内容合规**：
  - 多条件筛选（分类、学院、自提点、成色、价格区间、排序：最新/价格/热度）基于 MySQL 复合索引优化，结合 `EXPLAIN` 验证无全表扫描；关键词搜索支持 MySQL `FULLTEXT (title, description) WITH PARSER ngram`。
  - 发布商品与留言前经过内存级 **DFA（确定有限状态自动机）** 敏感词过滤引擎校验（支持热加载词库）。

### 5.3 孤品抢购与交易订单域（Order & Concurrency — 核心亮点）
针对校园二手最典型的 **“低价孤品（库存 = 1）多人同时点击抢购”** 场景，设计三层并发防护与可追溯状态机：

1. **防重提交（幂等层）**：
   - 前端打开确认下单页时请求 `POST /api/orders/idempotency-token` 获取一次性令牌存入 Redis（TTL 10 分钟）。
   - 下单请求头携带 `Idempotency-Key`，后端通过 **Redis Lua 脚本原子校验并删除**，同一令牌重复提交直接拒绝，防止网络重试或连点生成多笔订单。
2. **分布式锁防并发击穿数据库（锁层）**：
   - 以 `lock:item:{itemId}` 为键执行 **Redis Lua 原子加锁**（值为当前线程唯一 UUID，超时 10 秒）与 **Lua 原子解锁**（比对 UUID 一致才删除，杜绝误删他人锁）。
   - 买家禁止购买自己发布的商品（服务端强制校验）。
3. **数据库 CAS 乐观锁兜底（持久层最终一致性）**：
   - 支持单笔购买数量 `quantity >= 1`（孤品场景默认 `1`，UI 当 `stock == 1` 时隐藏数量选择框；多件同款允许 `1 <= quantity <= stock`）。
   - 在 MySQL `@Transactional` 事务中执行条件更新：
     ```sql
     UPDATE items
     SET stock = stock - #{quantity},
         locked_stock = locked_stock + #{quantity},
         status = CASE WHEN stock - #{quantity} = 0 THEN 'LOCKED' ELSE status END,
         version = version + 1
     WHERE id = #{itemId}
       AND status = 'ON_SALE'
       AND stock >= #{quantity}
       AND version = #{version}
     ```
   - 若影响行数 `!= 1`，立即回滚并抛出业务异常 `ITEM_OUT_OF_STOCK`，从数据库层面保证**绝对零超卖**。

#### 订单状态机与超时自动关单（无在线支付 · 线下自提面交模型）
网站仅展示商品标价，**不涉及在线资金支付**；订单负责在并发抢单时准确锁定库存、协调校内面交并跟踪履约状态：

```text
               [买家预订下单: 原子扣减 stock、增加 locked_stock]
                                   |
                                   v
            +-----------------------------------------------+
            |                PENDING_CONFIRM                |
            |   (待卖家接单确认面交时间/自提点, 默认24h超时) |
            +--------+-----------------------------+--------+
                     |                             |
     买家主动取消 / 卖家拒绝 /                      | 卖家接单确认,
     超时自动关单(扣卖家-1信用)                     | 系统生成6位面交核销码给买家
                     |                             v
                     |             +-------------------------------+
                     |             |        MEETUP_PENDING         |
                     |             |  (已锁单待线下验货付款, 7天上限)|
                     |             +-------+---------------+-------+
                     |                     |               |
                     |      双方协商取消 /  |               | 线下验货交款后:
                     |    管理员争议裁决取消 |               | 卖家输买家6位码
                     |                     |               | 或 买家确认收货
                     v                     v               v
            +-------------------+                   +-------------+
            |     CANCELLED     |                   |  COMPLETED  |
            | (原子回补库存)    |                   | (开放互评)  |
            +-------------------+                   +-------------+
```

- **状态流转与权限/违约规则（*我方按无支付校园面交场景明确定义*）**：
  - **`PENDING_CONFIRM` → `MEETUP_PENDING`**：仅**卖家**可执行“确认接单”（填写或确认约定面交时间与校内自提点），确认后系统为订单生成 6 位数字面交核销码（仅对买家可见）。
  - **`PENDING_CONFIRM` → `CANCELLED`**：买家可随时主动取消（不扣信用）、卖家可主动拒绝（不扣信用）；若超过 `app.order.confirm-timeout`（默认 **24 小时**，可配置为分钟/秒级方便测试）卖家仍未响应，由延迟队列自动关单回补库存，扣卖家信用 `-1`。
  - **`MEETUP_PENDING` → `COMPLETED`**：线下当面验货并站外付款后，**卖家输入买家出示的 6 位核销码** **或** **买家点击“确认已当面收货”**，任一操作即可将订单置为 `COMPLETED`，扣减 `locked_stock`（若 `stock == 0 && locked_stock == 0` 则商品置 `SOLD`），并向双方开放互评。
  - **`MEETUP_PENDING` → `CANCELLED`**：进入面交阶段后禁止单方静默取消，采用轻量协商流转（字段记录 `cancel_requested_by` / `cancel_reason`，不额外膨胀主状态枚举）——任一方发起取消申请，另一方同意即取消（不扣信用）；若对方超过 48 小时未响应或拒绝，可发起订单举报由管理员介入强制取消并可判责违约方（扣 `-3` 信用）。同时设置 **7 天最大面交保护期**（经 Outbox + 延迟队列触发），到期未完成自动关闭并释放库存，避免商品被永久锁死。
- **最终一致性保障（Transactional Outbox + Redis ZSet 延迟队列）**：
  - 下单（及进入 `MEETUP_PENDING`）事务内**同库同事务**插入 `outbox_event` 记录（`ORDER_CONFIRM_TIMEOUT` / `ORDER_MEETUP_TIMEOUT`），彻底避免“订单落库成功但写 Redis 失败”导致库存永久死锁。
  - Outbox 派发器将待处理事件投递至 `redis-state` 的 **ZSet 延迟队列**（`score = executeAtEpochMs`），并标记 `SENT`。
  - 延迟消费者定时扫描到期成员执行关单；同时配置低频兜底任务扫描 MySQL 超时未关闭订单，双保险防止 Redis 重启丢数据。
  - 关单执行采用条件更新 `WHERE id = ? AND status = #{expectedStatus}` 保证**幂等**，仅当状态成功切换为 `CANCELLED` 时才原子扣减 `locked_stock`、回补 `stock`，并仅在商品当前为 `LOCKED` 时恢复为 `ON_SALE`（若卖家已 `OFF_SHELF` 或管理员已 `REMOVED` 则不重新上架）。
  - 抽象 `DomainEventPublisher` 接口：生产默认 `OutboxRedisDelayPublisher`，本地可通过 Spring Profile 一键切换 `RabbitMqDelayPublisher`。

### 5.4 留言、实时私聊、站内通知与信用评价域（Messaging & Trust）
- **商品公开留言**：支持商品下提问与卖家/买家回复（两级结构），敏感词过滤，分页查询。
- **订单/商品实时私聊**：
  - 基于 **Spring WebSocket + STOMP**（通过 Cloudflare Tunnel 走 `wss://api.<domain>/ws`），在 STOMP `CONNECT` 握手阶段拦截并校验 JWT，拒绝未认证连接。
  - 聊天会话绑定 `(item_id, buyer_id, seller_id)`，所有消息先落库 `chat_message` 再实时推送给在线对端；离线对端上线后通过 REST 接口拉取未读计数与历史消息。
- **独立站内通知中心（*我方工程决策*）**：
  - 单独设计 `sys_notification` 表、REST 列表/已读接口与 STOMP `/user/queue/notifications` 实时推送通道（前端导航栏展示未读铃铛），避免系统事件污染买卖双方私聊记录。
  - 覆盖事件：订单创建/锁单/超时取消/完成、商品被举报下架、举报处理结果、管理员裁决通知。
- **交易互评与信用分**：
  - 仅 `COMPLETED` 状态订单允许买卖双方各评价一次（数据库唯一索引 `uk_order_reviewer(order_id, reviewer_id)` 防重复刷评）。
  - 评分（1–5 星）映射信用分增量（5 星 `+2`、4 星 `+1`、3 星 `0`、1–2 星 `-3`；卖家超时未接单 `-1`；管理员裁决面交放鸽子违约 `-3`；封顶 150 / 保底 0），并更新用户的累计好评率。

### 5.5 防刷限流与学院治理后台域（Governance & Admin）
- **多层限流防刷**：
  - 边缘层：Cloudflare WAF + Turnstile（覆盖注册、登录、商品发布、举报）。
  - 应用层：自定义 `@RateLimit(keyType = IP/USER, windowSeconds, maxRequests)` 注解 + Spring AOP + **Redis Lua 滑动窗口脚本**（运行于 `redis-state`），精准限流登录、抢单、发消息、申请上传凭证等高敏接口，触发限流返回 `HTTP 429`。
- **举报、封禁级联与管理后台（*封禁级联规则为我方工程决策*）**：
  - 学生可对商品或订单发起举报（填写原因并上传截图至私有 R2 桶 `campus-evidence-private`），管理员在后台列表页通过短效预签名 GET URL 审阅凭证并执行“忽略”“强制下架商品”或“封禁用户”。
  - **封禁用户级联编排（支持可逆解封 `UNBAN`）**：
    1. 将用户状态置为 `BANNED` 并更新 `token_valid_after`（同步写 MySQL 与 `redis-state`），立即踢下线所有会话；
    2. 将该用户名下所有 `ON_SALE` 商品自动置为 `OFF_SHELF` 并淘汰商品详情缓存；
    3. 自动取消该用户作为买家或卖家的所有未完成订单，原子回补对端商品库存并恢复合法在售状态，向所有受影响交易对端发送站内通知；
    4. 解封（`UNBAN`）仅恢复账号登录权限，已取消订单与已下架商品不自动恢复（由用户重新上架）。
  - 管理员可维护商品分类、学院列表、校内自提点（如“计算机学院一楼大厅”“图书馆南门”）和置顶公告。
  - 管理员所有写操作通过 AOP 自动写入 `audit_log` 审计表（操作人、目标类型/ID、变更前后摘要、IP、时间）。

---

## 6. 代码工程与质量保障设计

### 6.1 仓库目录结构（*我方工程决策*）
```text
Campus-Second-hand-Trading-Platform/
├── backend/
│   ├── pom.xml                  # Maven 父 POM (Spring Boot 3.4.x, Java 21)
│   ├── campus-common/           # 通用响应、错误码、异常、JWT、Lua 锁/限流、DFA 敏感词
│   ├── campus-domain/           # Entity、Mapper(MyBatis-Plus)、Domain Service、Outbox、R2 StorageService
│   └── campus-api/              # 启动类、Controller、Security、WebSocket、Flyway SQL、OpenAPI
├── frontend/                    # Vue 3 + TypeScript + Vite + Element Plus + Workers Static Assets 配置
├── deploy/
│   ├── docker-compose.dev.yml   # 本地开发: MySQL 8 + Redis 7 + MinIO (+ 可选 RabbitMQ profile)
│   ├── docker-compose.prod.yml  # 2C2G 香港 ECS 生产编排 (含内存限制与 cloudflared)
│   └── mysql/my.cnf             # 针对 2C2G 调优的 MySQL 配置
├── perf/                        # JMeter 压测脚本 (.jmx) 与压测报告说明
├── .github/workflows/           # CI 测试 + Docker 镜像构建推送 GHCR
└── docs/                        # 设计文档、接口与压测文档
```

### 6.2 可观测性、自动化测试与压测验证
- **健康检查与指标**：集成 `Spring Boot Actuator`（仅在容器内网暴露 `/actuator/health` 和 `/actuator/prometheus`，不对公网开放）与结构化 JSON 日志（含 `traceId` 贯穿单次请求，方便排查问题）。
- **自动化测试**：
  - 核心状态机流转、DFA 敏感词、Lua 限流与信用分计算编写单元测试；
  - 使用 **Testcontainers（MySQL + Redis）** 编写端到端并发抢单集成测试：模拟 50–100 个并发线程同时抢购 1 件孤品，断言**恰好成功 1 单、库存精确归零、无负库存、重复幂等 Token 全被拦截**。
- **性能压测**：提供 JMeter 压测脚本（本地 Docker 模拟同等限额容器或针对测试环境压测），验证**无缓存 vs Redis 防击穿缓存**的商品详情响应对比，以及**高并发抢单零超卖**实测表现。

---

## 7. 我方默认决策清单（供确认与调整）

以下工程与产品细节在讨论中未逐项指定，已按主流 Java 后端与 2C2G 安全实践预设，阅读确认时如有不同意见可随时调整：
1. **前端框架**：选用 **Vue 3 + TypeScript + Vite + Element Plus**，托管于 **Cloudflare Workers Static Assets**。
2. **Redis 缓存与状态双实例隔离**：将 200MB 预算拆分为 `redis-cache`（64MB，`allkeys-lru`，纯读缓存）与 `redis-state`（64MB，`noeviction` + AOF，承接锁/幂等/限流/双 Token 失效/延迟队列），防止缓存淘汰驱逐安全状态与分布式锁，同时 MySQL `users.token_valid_after` 作为认证兜底真源。
3. **Cloudflare R2 双桶隔离**：公开桶 `campus-items-public`（绑定 `img.<domain>` 存商品图）+ 私有桶 `campus-evidence-private`（仅通过 5 分钟预签名 GET URL 给举报人与管理员查看举报截图）。
4. **多件库存与在途锁定规则**：新增 `locked_stock` 字段追踪在途订单占用件数，支持单笔 `quantity >= 1`（孤品默认 1 且 UI 隐藏步进器）；在途锁定期间允许卖家下架剩余库存但不允许修改标题/价格/自提点。
5. **无支付面交超时与核销规则**：买家预订锁单后卖家默认 **24 小时**内确认接单（超时自动关单释放库存，配置项可调）；进入待面交后最长 **7 天**保护期，线下交款后卖家输买家 6 位核销码或买家点确认收货即完成；待面交取消需双方协商或管理员裁决。
6. **生产认证安全**：采用纯净生产模式，不放公开一键演示按钮；管理员由服务器环境变量启动时幂等创建，绝不入 Git/Flyway。
7. **独立站内通知与封禁级联**：新增 `sys_notification` 通知中心与 STOMP 推送，避免系统消息污染买卖私聊；封禁用户级联踢下线、下架在售商品并取消在途订单以释放对端库存（支持可逆解封）。
8. **数据库迁移**：使用 **Flyway** 管理所有 DDL 与基础字典种子数据（学院、分类、校内自提点），保证本地与生产表结构严格一致。
9. **代码部署方式**：通过 **GitHub Actions** 构建后端 Docker 镜像推送至 **GHCR（GitHub Container Registry）**，ECS 拉取镜像重启，避免 2C2G 本机编译爆内存。
10. **子域名约定**：主站 `https://<domain>`、后端 `https://api.<domain>`、R2 图片 `https://img.<domain>`。

---

## 8. 留给实施计划（Builder）决定的细节

以下实现级细节无需在设计文档中锁死，将在进入实施计划（`writing-plans`）与编码阶段确定：
- MySQL 每张表的完整字段清单、索引命名与 Flyway 迁移脚本拆分粒度；
- RESTful API 的具体路径参数、DTO 字段命名与统一错误码分段；
- 前端页面组件结构、配色主题与移动端断点细节；
- 具体的 JUnit 5 / Testcontainers 用例组织方式与 GitHub Actions 缓存优化细节。
