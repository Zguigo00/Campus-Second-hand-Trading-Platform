# 性能压测与零超卖验证手册（JMeter）

本目录提供与 2C2G 容器限额架构配套的 Apache JMeter 5.6+ 非 GUI 压测脚本，用于复现两类核心后端性能与并发指标：

1. **商品详情 Redis 三层防击穿/穿透/雪崩缓存压测**：`campus-item-detail-cache-test.jmx`
2. **高并发孤品抢单零超卖 + 幂等防重压测**：`campus-order-spike-zero-oversell.jmx`

> 建议在本地 Docker Compose（`deploy/docker-compose.dev.yml`）或独立测试环境执行压测，避免直接冲击公网 Cloudflare WAF/限流策略与生产数据库。

---

## 1. 商品详情缓存压测（缓存命中 vs 穿透防护）

```bash
jmeter -n -t perf/campus-item-detail-cache-test.jmx \
  -JPROTOCOL=http -JHOST=127.0.0.1 -JPORT=8080 \
  -JITEM_ID=1 -JTHREADS=100 -JLOOPS=50 \
  -l perf/results-item-cache.jtl -e -o perf/report-item-cache
```

### 观测要点
- `GET /api/items/{ITEM_ID}`：验证 `redis-cache`（`allkeys-lru`）热 Key 命中与分布式互斥锁回源，对比冷启动与热缓存的 QPS 与 P99 耗时。
- `GET /api/items/999999999`：验证不存在商品的短 TTL 空值缓存（Null Value Caching）拦截穿透，MySQL QPS 保持平稳。
- 浏览量异步批量回写：压测结束后检查 `items.view_count` 与 `redis-cache` 计数合并同步。

---

## 2. 50 并发抢购孤品零超卖压测

### 准备买家 JWT CSV（`perf/buyer_tokens.csv`）
使用测试账号登录获取与并发线程数一致（如 50 个不同买家，以避开单用户每分钟 20 次幂等令牌限流）的有效 `accessToken`，按如下格式保存至 `perf/buyer_tokens.csv`：
```csv
BUYER_JWT
eyJhbGciOiJIUzI1NiJ9...
eyJhbGciOiJIUzI1NiJ9...
```

### 执行集合点并发抢单
> 注意：JMeter `CSVDataSet` 相对路径以 `.jmx` 所在目录（`perf/`）为基准，因此传 `-JTOKENS_CSV=buyer_tokens.csv` 或绝对路径。
```bash
jmeter -n -t perf/campus-order-spike-zero-oversell.jmx \
  -JPROTOCOL=http -JHOST=127.0.0.1 -JPORT=8080 \
  -JITEM_ID=1 -JPICKUP_POINT_ID=1 -JTHREADS=50 \
  -JTOKENS_CSV=buyer_tokens.csv \
  -l perf/results-order-spike.jtl -e -o perf/report-order-spike
```

### 零超卖断言核验 SQL
压测结束后执行以下 SQL（对应三层防线：`@Idempotent` + Redis Lua 锁 + MySQL CAS 乐观锁）：
```sql
SELECT id, status, stock, locked_stock, version FROM items WHERE id = 1;
-- 预期：stock = 0, locked_stock = 1, status = 'LOCKED'

SELECT COUNT(*) AS order_count FROM orders WHERE item_id = 1 AND status <> 'CANCELLED';
-- 预期：order_count = 1（恰好成功 1 单，其余 49 个并发请求均返回 HTTP 409 或 429）
```

> 仓库中已内置自动化 **Testcontainers（MySQL 8.0 + 双 Redis 7.4）** 并发集成测试 [`OrderConcurrencyIntegrationTest.java`](../backend/campus-api/src/test/java/com/campus/trading/api/order/OrderConcurrencyIntegrationTest.java)，每次 GitHub Actions CI 均自动实测 50 线程并发抢单零超卖。
