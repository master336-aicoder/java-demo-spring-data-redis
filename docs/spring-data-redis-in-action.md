# Spring Data Redis 深度实战：从配置坑到原理，再到五大数据结构与分布式实战

> 本文所有代码、配置与运行结果均来自本地真实环境：JDK 1.8.0_131 + Spring Boot 2.7.18 + Spring Data Redis 2.7.x + Lettuce，连接本地 **Redis 3.2.100**（带密码）。8 个集成测试全部通过，所有 HTTP 接口均用真实 Redis 请求验证。配套工程：`java-demo-spring-data-redis`。

---

## 一、引言：Spring Data Redis 到底封装了什么

用原生 Jedis/Lettuce 操作 Redis，你要自己管理连接、序列化、异常转换、事务和连接池。Spring Data Redis 做的事可以浓缩成三句话：

1. **统一 API**：把 Redis 命令封装成 `RedisTemplate` / `StringRedisTemplate`，五种数据结构各有 `opsForXxx()`。
2. **自动序列化**：对象 ↔ Redis 字节的转换交给 `RedisSerializer`，业务代码只碰 Java 对象。
3. **融入 Spring 生态**：连接工厂纳入容器、异常翻译成 `DataAccessException`、缓存抽象 `@Cacheable` 无缝对接。

但"封装"带来便利的同时，也埋下了一批**配置坑**——序列化器没配对，key 变成二进制乱码；缓存没设 TTL，脏数据永久驻留；Lua 脚本用错模板，参数对不上。本文把这些坑一个个踩给你看，再讲清背后的原理。

---

## 二、环境与技术选型

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Spring Boot | 2.7.18 | JDK 8 兼容主线 |
| Spring Data Redis | 2.7.x | Boot BOM 托管 |
| Redis Server | 3.2.100 | 本地 `D:\program\Redis-x64-3.2.100`，6379 端口，密码 `redis` |
| 客户端 | Lettuce | Boot 默认，基于 Netty，线程安全、支持异步 |
| 连接池 | commons-pool2 | **不显式引入则连接池配置不生效** |
| 序列化 | GenericJackson2JsonRedisSerializer | 带类型信息，能还原 POJO |

应用端口 `8084`，所有测试 key 统一 `ssd:` 前缀，不触碰 Redis 中的 42 个历史 key。

---

## 三、配置坑（上）：序列化——最容易被忽视的第一坑

### 3.1 坑现场：默认 RedisTemplate 的 key 是二进制乱码

如果你什么都不配，直接用 `new RedisTemplate()`，它默认用 `JdkSerializationRedisSerializer`。往 Redis 里 set 一个 `"name"` 的 key，用 redis-cli 看到的是：

```
\xac\xed\x00\x05t\x00\x04name   ← key 被 JDK 序列化了
```

后果有三：
- redis-cli 里没法读、没法手动排查；
- 存对象必须 `implements Serializable`，否则 `SerializationException`；
- Java 专有格式，跨语言（Python/Go）完全读不了。

### 3.2 正确配置（核心代码）

```java
@Configuration
public class RedisConfig {

    @Bean
    public GenericJackson2JsonRedisSerializer genericJsonSerializer() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());          // 支持 LocalDateTime
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.ANY);
        // 关键：写入 @class 类型信息，否则 List<User> 取出来变 LinkedHashMap → ClassCastException
        mapper.activateDefaultTyping(mapper.getPolymorphicTypeValidator(),
                ObjectMapper.DefaultTyping.NON_FINAL,
                JsonTypeInfo.As.PROPERTY);
        return new GenericJackson2JsonRedisSerializer(mapper);
    }

    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory,
                                                        GenericJackson2JsonRedisSerializer jsonSerializer) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        RedisSerializer<String> str = new StringRedisSerializer();
        template.setKeySerializer(str);          // key → 明文
        template.setHashKeySerializer(str);
        template.setValueSerializer(jsonSerializer);       // value → 带类型的 JSON
        template.setHashValueSerializer(jsonSerializer);
        template.afterPropertiesSet();
        return template;
    }
}
```

### 3.3 真实效果

存入一个 `UserHolder` 对象（id=1, name=张三, age=28），redis-cli 直接读到：

```json
{"@class":"com.example.redisdemo.service.StringStructureService$UserHolder","id":1,"name":"张三","age":28}
```

- key 是明文 `ssd:str:obj:1`（`KEYS ssd:*` 可见）；
- value 带 `@class`，取出来仍是 `UserHolder` 类型，中文正常；
- `@class` 是"带类型"的代价——多存几十字节，换来反序列化安全。

### 3.4 两个模板怎么选

| 模板 | key/value 序列化 | 适用场景 |
| --- | --- | --- |
| `StringRedisTemplate` | 都是 String | 字符串、计数器、简单结构、要和别的语言互通 |
| `RedisTemplate<String,Object>` | String key + JSON value | 存 Java 对象、List<POJO>，需要还原类型 |

**关键提醒**：两个模板操作的是**同一个 Redis 数据库**，但序列化器不同。用 `RedisTemplate` 存的 JSON 对象，用 `StringRedisTemplate` 读会拿到裸 JSON 字符串——本工程 `/string/object` 接口特意同时展示了两种读法。

---

## 四、配置坑（下）：连接池、超时与缓存

### 4.1 连接池：配了却不生效？

```yaml
spring:
  redis:
    lettuce:
      pool:
        enabled: true
        max-active: 8
        max-idle: 8
        min-idle: 0
        max-wait: -1ms
        time-between-eviction-runs: 30s
```

**坑**：这些参数只有在 classpath 里有 `commons-pool2` 时才生效。Boot 的 `spring-boot-starter-data-redis` **默认不带**它——很多人配了半天连接池，实际用的还是默认连接。必须在 `pom.xml` 显式加：

```xml
<dependency>
    <groupId>org.apache.commons</groupId>
    <artifactId>commons-pool2</artifactId>
</dependency>
```

**参数语义**：
- `max-active: 8` — 最大连接数，`<=0` 无限制；
- `max-wait: -1ms` — 池耗尽时的最大等待，`-1` 无限等待（**生产建议设具体值**，避免线程永久阻塞）；
- `min-idle: 0` — 最小空闲；设正数会有后台 eviction 任务保底连接，但会持续占用资源；
- `time-between-eviction-runs` — 空闲连接检测周期。

### 4.2 timeout 不是连接超时

`spring.redis.timeout: 3s` 是**命令执行超时**——慢命令（如大 `KEYS`、复杂 Lua）超过就抛 `RedisCommandTimeoutException`。很多人误以为它是"连接建立超时"，排查连接问题时方向就错了。真正的连接超时在 `lettuce` 客户端参数里配。

### 4.3 缓存永久脏数据：TTL 坑

`RedisCacheManager` 默认 TTL 是 0（永不过期）。数据变了但缓存没失效，就是永久脏数据。核心配置（本工程 `CacheConfig`）：

```java
@Bean
public RedisCacheManager cacheManager(RedisConnectionFactory factory,
                                      GenericJackson2JsonRedisSerializer jsonSerializer) {
    RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
            .entryTtl(Duration.ofSeconds(60))                    // 必须设 TTL
            .disableCachingNullValues()                           // 不缓存 null
            .serializeKeysWith(RedisSerializationContext.SerializationPair
                    .fromSerializer(new StringRedisSerializer()))
            .serializeValuesWith(RedisSerializationContext.SerializationPair
                    .fromSerializer(jsonSerializer))
            .prefixKeysWith("ssd:cache:");                       // key 前缀隔离
    return RedisCacheManager.builder(factory).cacheDefaults(config).build();
}
```

**缓存命中实测**（接口 `/cache/get?id=8` 连续三次）：

```
1st: dbQueryCount=1   （查 DB，写缓存）
2nd: dbQueryCount=1   （命中缓存）
3rd: dbQueryCount=1   （命中缓存）
```

三次查询，`getUserFromDb` 真实方法只执行了 1 次——缓存确实生效。执行 `/cache/evict` 后再查，计数升到 2，证明失效正确。

---

## 五、原理：Spring Data Redis 的请求链路

理解原理，才能知道坑从哪来。一次 `stringRedisTemplate.opsForValue().get("k")` 背后：

```
你的代码
  ↓  RedisTemplate.opsForValue().get(key)
RedisTemplate.execute(RedisCallback)
  ↓  从 RedisConnectionFactory 借连接（LettuceConnectionFactory → 连接池）
RedisConnection（Lettuce 实现，基于 Netty）
  ↓  key 经 keySerializer 序列化成 byte[]
  ↓  发送 RESP 协议命令: *2\r\n$3\r\nGET\r\n$1\r\nk\r\n
Redis Server 执行命令，返回 RESP 响应
  ↓  value 经 valueSerializer 反序列化成 Java 对象
回到你的代码
```

**几个原理要点**：

1. **RESP 协议**：Redis 客户端和服务端用 RESP（REdis Serialization Protocol）通信，命令和响应都是带长度的二进制帧。所以任何对象都必须先序列化成 `byte[]`——这就是序列化器存在的根本原因。
2. **连接工厂**：`LettuceConnectionFactory` 管理连接。Lettuce 基于 Netty，**一个连接可被多个线程共享**（线程安全），这点和 Jedis 不同（Jedis 连接非线程安全，必须靠池隔离）。
3. **Lettuce 共享原生连接的坑**：如果通过 `redisTemplate.execute((RedisCallback) conn -> conn.getNativeConnection())` 拿到原生连接直接多线程用，会破坏线程安全。Spring 的 `RedisTemplate` 内部使用是安全的，问题只出在你自己拿原生连接乱用。
4. **异常翻译**：Lettuce 抛的 `RedisException` 被翻译成 Spring 的 `DataAccessException` 体系，所以你的代码不用 catch 各家客户端的私有异常。
5. **缓存抽象**：`@Cacheable` 是 AOP 拦截，方法调用前先查 `CacheManager`，命中直接返回，未命中执行方法再写缓存。它和 `RedisTemplate` 共用同一个连接工厂。

---

## 六、五大数据结构实战（核心代码）

### 6.1 String / Key：计数器、TTL、原子占位

```java
// 带过期时间写入（坑：不加 TTL 的 key 永久占内存）
stringRedisTemplate.opsForValue().set("ssd:str:k1", "hello", Duration.ofSeconds(60));
Long ttl = stringRedisTemplate.getExpire("ssd:str:k1", TimeUnit.SECONDS); // -2不存在 / -1永久

// SET NX EX：原子占位，分布式锁/防重基石
Boolean ok = stringRedisTemplate.opsForValue()
        .setIfAbsent("ssd:lock:order-1", requestId, 30, TimeUnit.SECONDS);

// 原子自增：计数器/限流
Long n = stringRedisTemplate.opsForValue().increment("ssd:str:counter:test");
```

**为什么 `setIfAbsent(key, val, ttl)` 而不是 `setNx` + `expire` 两步？** 两步之间进程若崩溃，key 没有 TTL 就成永久锁（死锁）。单条 `SET NX EX` 是原子的，杜绝这个窗口。

### 6.2 Hash：对象字段读写

```java
stringRedisTemplate.opsForHash().putAll("ssd:coll:hash:u1", fields);
Object name = stringRedisTemplate.opsForHash().get("ssd:coll:hash:u1", "name");
Long age = stringRedisTemplate.opsForHash().increment("ssd:coll:hash:u1", "age", 1);
```

Hash 适合对象：能单字段读写（比整个 JSON 反序列化省带宽），字段数值可原子 increment。

### 6.3 List：FIFO 队列 / 最新列表

```java
stringRedisTemplate.opsForList().rightPushAll("ssd:coll:list:q1", "a", "b", "c");
List<String> all = stringRedisTemplate.opsForList().range("ssd:coll:list:q1", 0, -1);
String head = stringRedisTemplate.opsForList().leftPop("ssd:coll:list:q1"); // 队头出 → FIFO
```

`rightPush` + `leftPop` = 先进先出队列；`leftPush` + `rightPop` 同理。

### 6.4 Set：去重与集合运算

```java
setAdd("setA", "a", "b", "c", "a");  // a 重复，自动去重 → 3 个
Set<String> common = stringRedisTemplate.opsForSet().intersect("setA", "setB"); // 交集：共同好友/标签
```

### 6.5 ZSet：有序排行榜 / 延迟队列

```java
opsForZSet().add("ssd:coll:zset:rank", "Alice", 100);
opsForZSet().add("ssd:coll:zset:rank", "Bob", 200);
Set<String> top2 = opsForZSet().reverseRange("ssd:coll:zset:rank", 0, 1); // 按 score 倒序
```

实测：top2 = `[Bob, Cindy]`（score 200/150），`rangeByScore(100,180)` = `[Alice, Cindy]`。ZSet 靠 score 排序，是排行榜和延迟队列的核心结构。

---

## 七、高级实战：Pipeline / 事务 / Lua

### 7.1 Pipeline：减少 RTT，但不保证原子

```java
stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
    for (int i = 0; i < count; i++) {
        connection.stringCommands().set(
                ("ssd:adv:pipe:" + i).getBytes(UTF_8),
                ("v" + i).getBytes(UTF_8));
    }
    return null; // executePipelined 忽略回调返回值
});
```

**原理**：Pipeline 把多条命令打包一次发往服务端，省掉 N-1 次网络往返（RTT）。**它不保证原子性**——命令仍可能被其他客户端插入交错执行。要原子用事务或 Lua。

**实测**（500 条写入）：

```
逐条 set:  331 ms
Pipeline:  118 ms     ← 约 2.8 倍提升
```

### 7.2 事务：MULTI / EXEC

```java
stringRedisTemplate.execute(new SessionCallback<List<Object>>() {
    public <K,V> List<Object> execute(RedisOperations<K,V> operations) {
        RedisOperations<String,String> ops = (RedisOperations<String,String>) operations;
        ops.multi();                                    // MULTI
        ops.opsForValue().set("ssd:adv:tx:a", "100");
        ops.opsForValue().increment("ssd:adv:tx:a", 1);
        ops.opsForValue().set("ssd:adv:tx:b", "done");
        return ops.exec();                              // EXEC，返回每条结果
    }
});
```

**原理**：`MULTI` 后命令入队不执行，`EXEC` 时才原子批量执行。实测返回 `[true, 101, true]`。用 `SessionCallback` 是为了保证同一连接（事务必须在同一连接上）。`WATCH` 可实现乐观锁。

### 7.3 Lua 脚本：服务端原子 + 逻辑判断

```java
DefaultRedisScript<Long> script = new DefaultRedisScript<>();
script.setScriptText(
    "if redis.call('get', KEYS[1]) == ARGV[1] then " +
    "  redis.call('set', KEYS[1], ARGV[2]); return 1 " +
    "else return 0 end");
script.setResultType(Long.class);
Long r = stringRedisTemplate.execute(script,
        Collections.singletonList("ssd:adv:lua:k"), "old", "new");
```

**Lua vs 事务**：事务只能批量执行，Lua 能在服务端做条件判断（CAS、限流、库存扣减），且天然原子。

**踩坑实录（坑 10）**：最初用 `redisTemplate`（JSON 序列化器）执行这段脚本，`expected="old"` 被序列化成带引号的 `"\"old\""`，与 Redis 里存的裸字符串 `old` 永远不等，CAS 恒返回 0。**修正：Lua 脚本用 `stringRedisTemplate` 执行**，保证参数是裸字符串。这是集成测试真实跑出来的失败，不是理论推演。

**实测**：`compareAndSetResult=1`、`finalValue=new`；再次用旧值 CAS 返回 0。

---

## 八、分布式锁：生产级要点

```java
@Component
public class RedisDistributedLock {
    // 安全释放：value 匹配才删除，Lua 原子执行
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
        "if redis.call('get', KEYS[1]) == ARGV[1] then " +
        "  return redis.call('del', KEYS[1]) else return 0 end", Long.class);

    public String tryLock(String key, long ttlSeconds) {
        String requestId = UUID.randomUUID().toString();
        Boolean ok = stringRedisTemplate.opsForValue()
                .setIfAbsent("ssd:lock:" + key, requestId, ttlSeconds, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(ok) ? requestId : null;   // requestId 是解锁凭证
    }

    public boolean unlock(String key, String requestId) {
        Long r = stringRedisTemplate.execute(UNLOCK_SCRIPT,
                Collections.singletonList("ssd:lock:" + key), requestId);
        return Long.valueOf(1L).equals(r);
    }
}
```

**两个致命坑**：

1. **加锁与设 TTL 必须原子**：用 `setIfAbsent(key, val, ttl)`，不要 `setNx` 后再 `expire`——两步之间崩溃会导致锁永不过期（死锁）。
2. **解锁必须校验 value**：假设 A 持锁但业务超时导致锁过期，B 获得锁；此时 A 执行完直接 `DEL`，会误删 B 的锁。所以删之前用 Lua 比对 `requestId`，比对+删除原子完成。

**生命周期实测**：

```
首次加锁: OK
再次加锁: FAIL(expected)   ← 同一把锁不能重复获取
释放首次: true
释放后加锁: OK
```

**进阶提示**：单机 Redis 锁用上述方案足够；Redis Cluster 主从切换下可能出现锁丢失，要用 Redlock（Redisson 已实现）或数据库锁兜底。

---

## 九、发布订阅与缓存抽象

### 9.1 发布订阅（Pub/Sub）

```java
@Bean
public RedisMessageListenerContainer listenerContainer(
        RedisConnectionFactory factory, MessageListenerAdapter adapter, ChannelTopic topic) {
    RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    container.setConnectionFactory(factory);
    container.addMessageListener(adapter, topic);
    return container;
}
```

用 `convertAndSend` 发布，`MessageListenerAdapter` 接收。实测发布瞬间读取 `received` 为空，1 秒后拿到 `["hello-redis"]`——**Pub/Sub 是异步的，且消息不持久化**：订阅者不在线时消息直接丢弃，没有重放机制。需要可靠投递请用 Redis Stream 或专业 MQ。

### 9.2 缓存抽象 @Cacheable

```java
@Cacheable(value = "user", key = "#id", unless = "#result == null")
public User getUserFromDb(Long id) {
    dbQueryCount.incrementAndGet();       // 统计真实 DB 查询次数
    return new User(id, "user-" + id, ...);
}

@CacheEvict(value = "user", key = "#id")
public void evictUser(Long id) { }
```

**坑（AOP 自调用失效）**：同类内部方法 A 调 B，`@Cacheable` 不生效（和 `@Transactional` 同理，都基于代理）。**坑（key 稳定性）**：显式写 `key = "#id"` 比默认拼参数稳定。**坑（缓存穿透）**：查不存在的数据反复穿透 DB，本工程用 `unless` + `disableCachingNullValues` 处理，生产可加布隆过滤器。

---

## 十、踩坑清单（12 条速查）

| # | 坑 | 现象 | 解法 |
| --- | --- | --- | --- |
| 1 | 默认 JDK 序列化 | key 变 `\xac\xed` 二进制乱码 | 配 StringRedisSerializer + JSON |
| 2 | JSON 不带类型 | 取出变 LinkedHashMap → ClassCastException | GenericJackson 写 `@class` |
| 3 | 缓存无 TTL | 永久脏数据 | entryTtl() |
| 4 | 连接池不生效 | 配了参数没用 | 加 commons-pool2 依赖 |
| 5 | 锁 setNx+expire 两步 | 崩溃导致死锁 | setIfAbsent(key,val,ttl) 原子 |
| 6 | 解锁不校验 value | 误删他人锁 | Lua 比对 requestId |
| 7 | @Cacheable 自调用 | 缓存不生效 | 拆类或用 AopContext |
| 8 | 缓存 key 不稳定 | 命中率异常 | 显式 `key="#id"` |
| 9 | 缓存穿透 | 空数据反复查 DB | 布隆过滤器 / 空值哨兵 |
| 10 | Lua 用错模板 | CAS 恒返回 0 | 用 stringRedisTemplate 执行 |
| 11 | timeout 认知错 | 排查连接问题方向错 | 它是命令超时，非连接超时 |
| 12 | 无脑 KEYS | 大数据量阻塞 Redis | 用 SCAN（本工程 clean 用 SCAN） |

---

## 十一、最佳实践总结

1. **序列化**：key 用 String，value 用带类型的 JSON；Redis 里 key 必须可读，这是可运维的底线。
2. **TTL 是默认项**：任何写入都问自己"这个 key 什么时候过期"。
3. **原子性三件套**：`setIfAbsent` 加锁、Lua 做复杂 CAS、事务做批量——别用两步命令模拟原子操作。

**原子性工具选型**：

| 场景 | 工具 |
| --- | --- |
| 简单计数/占位 | `INCR` / `SET NX EX` |
| 批量写入提速 | Pipeline（不保证原子） |
| 批量原子执行 | MULTI/EXEC 事务 |
| 服务端条件判断 | Lua 脚本 |
| 分布式互斥 | SET NX EX + Lua 安全释放 |

**其余实践**：

4. **Lettuce 连接别乱用原生**：`RedisTemplate` 内部使用是安全的，自己拿 `getNativeConnection()` 跨线程用会翻车。
5. **Pub/Sub 不持久化**：要可靠消息用 Stream/MQ。
6. **key 设计**：统一前缀（`ssd:`）+ 冒号分层（`ssd:coll:hash:u1`），便于 SCAN、隔离和排查。

---

## 附录：复现命令

```bash
# 启动 Redis（本机已装，带密码 redis）
cd D:/program/Redis-x64-3.2.100
redis-server.exe redis.windows.conf

cd D:/program/java-demo-spring-data-redis
mvn clean package -DskipTests

# 集成测试（8 例，直连本地 Redis）
mvn test

# 启动应用（端口 8084）
java -jar target/java-demo-spring-data-redis-1.0.0.jar

# HTTP 冒烟
curl "http://127.0.0.1:8084/api/redis/string/set?key=k1&value=hello&ttl=60"
curl "http://127.0.0.1:8084/api/redis/string/object?id=1"
curl -s "http://127.0.0.1:8084/api/redis/pipeline-vs-naive?count=500"
curl -s "http://127.0.0.1:8084/api/redis/lock?key=order-1"
curl -s "http://127.0.0.1:8084/api/redis/cache/get?id=8"

# redis-cli 观察明文 key
redis-cli -a redis KEYS 'ssd:*'
redis-cli -a redis GET 'ssd:str:obj:1'
```
