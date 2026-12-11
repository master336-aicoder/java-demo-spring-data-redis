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

---

# 关于作者

> 源码猿（master336）—— 一个把「踩过的坑」写成「别人脚下的路」的技术作者。

## 一句话介绍

**源码猿（master336）**，现就职于**某公司**，担任**高级技术架构师 / 产品售前专家**（腾讯云开发者社区认证）。长期深耕 Java 后端与分布式架构，近年将主要精力投向 **AI Agent、大模型私有化部署与工程化落地**，坚持用「能跑通、可复现、讲原理」的标准写每一篇文章。

## 身份与平台

| 平台 | 主页 | 身份 / 荣誉 |
| --- | --- | --- |
| CSDN 博客 | [master336.blog.csdn.net](https://master336.blog.csdn.net) | 人工智能领域**新星创作者**，原力等级 **298**，累计获赞 **461** 次、评论 **86** 条 |
| 腾讯云开发者社区 | [cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800) | 认证作者 · 某公司｜高级技术架构师、产品售前专家 |

## 技术视野

作者的写作版图横跨「从底层到应用、从传统工程到 AI 原生」的完整链路：

- **后端与架构**：Java、Spring / SpringBoot / SpringCloud、微服务架构、Maven
- **数据与存储**：MySQL、Redis、PostgreSQL、Greenplum、GaussDB、ETL 与大数据处理
- **运维与基础设施**：Linux、Nginx、操作系统、网络协议（TCP/UDP、HTTP/HTTPS、OSI 七层模型）、RabbitMQ
- **前端与客户端**：JavaScript、CSS、Vue.js、HTML、Android、微信小程序
- **AI 与智能化**：机器学习、NLP、图像处理、数据分析、AIGC
- **AI 工程化（近期主线）**：AI Agent 架构与多智能体协同、Ollama / ComfyUI 私有大模型部署、MCP 协议、Skill 资产化、大模型评测与上下文召回

## 写作风格

不同于「Hello World 式」的速食教程，作者的文章有三个鲜明特点：

1. **讲透原理** —— 不满足于告诉你「怎么做」，更在意解释「为什么这么做」；
2. **给出可落地的工程** —— 完整目录结构、核心代码、硬件选型、避坑清单，拿来就能改；
3. **有数据、有出处** —— 明确区分哪些是实测、哪些是预测、哪些不可横向比较，拒绝拍脑袋结论。

近期在腾讯云开发者社区连续产出《用 CodeArts 把一个自托管云相册真正做完》《Ollama 私有大模型部署与生态配置完全指南》《从零构建 AI Agent：一份写给工程师的深度开发指南》《一次讲透 HTTP 与 HTTPS》等长文，几乎保持日更节奏。

## 联系方式

- CSDN：[https://master336.blog.csdn.net](https://master336.blog.csdn.net)
- 腾讯云开发者社区：[https://cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800)

---

## ☕ 支持作者

看到这里，说明你已经陪我读到了文章的最后。

如果这些文字曾经帮你**少踩一个坑、少熬一个夜、少走一次弯路**，那它就是有价值的。写作这件事，靠的不只是兴趣，还有一台够用的机器、几个付费的实验环境、以及愿意花在查证与实测上的时间。

**你的每一份支持，都会变成下一篇文章里的一个真实实验、一次更深入的拆解。**

> 不用有压力 —— 一杯咖啡的钱，就足够让我开心很久。
> 当然，一个点赞、一条评论、一次转发，同样是最好的鼓励。

### 打赏渠道

<div align="center">

| 微信支付 | 支付宝 |
| :---: | :---: |
| ![微信支付二维码](images/wx.png) | ![支付宝二维码](images/zfb.jpg) |
| *推荐使用微信支付* | *支持信用卡 / 花呗付款* |

</div>

### 不打烊的支持方式

如果不方便打赏，下面这些同样珍贵：

- 👍 **点赞** —— 让更多人看到这篇内容
- ⭐ **收藏** —— 下次要用时能第一时间找到
- 💬 **评论** —— 你的问题常常是下一篇选题的起点
- 🔗 **转发** —— 把有用的东西分享给需要的朋友

感谢每一位读到这里的人。我们下篇文章见。

---

*Made with ❤️ by 源码猿（master336）*
