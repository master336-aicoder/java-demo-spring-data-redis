# Java Demo: Spring Data Redis 深度实战

一个覆盖 Spring Data Redis 主流使用方式的可运行示例工程，融入 **12 个真实配置坑**，连接本地 Redis（3.2.100，带密码）完成真实验证。8 个集成测试全部通过，所有 HTTP 接口均用真实 Redis 请求验证。

## 技术栈

| 组件 | 版本 |
| --- | --- |
| JDK | 1.8.0_131 |
| Spring Boot | 2.7.18 |
| Spring Data Redis | 2.7.x（Boot BOM 托管） |
| Redis Server | 3.2.100（本地 6379，密码 redis） |
| 客户端 | Lettuce（基于 Netty，线程安全） |
| 连接池 | commons-pool2（需显式引入） |
| 序列化 | GenericJackson2JsonRedisSerializer（带 `@class` 类型信息） |
| Maven | 3.6.3 |

## 前置：启动 Redis

本机 Redis 位于 `D:\program\Redis-x64-3.2.100`，默认未启动：

```bash
cd /d/program/Redis-x64-3.2.100
./redis-server.exe redis.windows.conf       # 密码在 conf 第 443 行：requirepass redis
./redis-cli.exe -a redis PING               # → PONG
```

## 覆盖的使用方式

1. **序列化配置**：StringRedisTemplate（明文）vs RedisTemplate（JSON 对象），GenericJackson 带类型
2. **String/Key**：TTL、setIfAbsent（SET NX EX 原子占位）、原子自增 incr
3. **Hash**：putAll / get / 字段 increment
4. **List**：rightPush + leftPop 实现 FIFO 队列
5. **Set**：去重、intersect 交集（共同好友）
6. **ZSet**：score 排序、reverseRange 排行榜、rangeByScore
7. **Pipeline 批量**：executePipelined，实测 500 条 331ms → 118ms
8. **事务**：SessionCallback + MULTI/EXEC
9. **Lua 脚本**：服务端原子 CAS，含参数序列化坑
10. **分布式锁**：setIfAbsent 原子加锁 + Lua 校验 value 安全解锁
11. **发布订阅**：MessageListenerContainer + convertAndSend
12. **缓存抽象**：@Cacheable / @CacheEvict + RedisCacheManager（TTL + JSON + 前缀）
13. **安全清理**：用 SCAN（非 KEYS）只删 `ssd:` 前缀测试 key，不碰历史数据

## 12 个配置坑（详见博客第十章）

| # | 坑 | 解法 |
| --- | --- | --- |
| 1 | 默认 JDK 序列化 → key 二进制乱码 | StringRedisSerializer + JSON |
| 2 | JSON 不带类型 → ClassCastException | GenericJackson 写 `@class` |
| 3 | 缓存无 TTL → 永久脏数据 | entryTtl() |
| 4 | 连接池配了不生效 | 加 commons-pool2 依赖 |
| 5 | setNx+expire 两步 → 死锁 | setIfAbsent(key,val,ttl) |
| 6 | 解锁不校验 value → 误删他人锁 | Lua 比对 requestId |
| 7 | @Cacheable 自调用失效 | 拆类 / AopContext |
| 8 | 缓存 key 不稳定 | 显式 `key="#id"` |
| 9 | 缓存穿透 | 布隆过滤器 / 空值哨兵 |
| 10 | Lua 用错模板 → CAS 恒 0 | 用 stringRedisTemplate 执行 |
| 11 | timeout 误认为连接超时 | 它是命令超时 |
| 12 | 大范围 KEYS 阻塞 | 用 SCAN |

## 运行与验证

```bash
cd D:/program/java-demo-spring-data-redis
mvn clean package -DskipTests
java -jar target/java-demo-spring-data-redis-1.0.0.jar   # 端口 8084

# 集成测试（直连本地 Redis，8 例）
mvn test

# HTTP 冒烟
./verify.sh
```

## 实测结论

- 8/8 集成测试通过；序列化 round-trip 保留类型与中文；Pipeline 比逐条快约 2.8x。
- 缓存连续 3 次查询 DB 只查 1 次，@CacheEvict 后重新查库。
- 发布订阅异步送达（发布瞬间为空，1 秒后收到），印证 Pub/Sub 不持久化。
- redis-cli 直接读到明文 key（如 `ssd:str:obj:1`）与带 `@class` 的 JSON value。
- 所有测试 key 用 `ssd:` 前缀隔离，验证后可一键清理，Redis 中原有 42 个 key 未受影响。

## 核心代码

- `config/RedisConfig.java` — 序列化配置（坑 1、2）
- `config/CacheConfig.java` — 缓存 TTL + JSON + 前缀（坑 3）
- `service/StringStructureService.java` — String/TTL/原子操作
- `service/CollectionStructureService.java` — Hash/List/Set/ZSet
- `service/AdvancedService.java` — Pipeline/事务/Lua（坑 10）
- `lock/RedisDistributedLock.java` — 分布式锁（坑 5、6）
- `pubsub/RedisPubSub.java` — 发布订阅
- `service/CacheService.java` — 缓存抽象（坑 7、8、9）
- `test/RedisIntegrationTest.java` — 8 个集成测试

深度解析见 `docs/spring-data-redis-in-action.md`（原理、配置坑、核心代码、真实数据）。
