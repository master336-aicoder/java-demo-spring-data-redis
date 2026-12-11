package com.example.redisdemo;

import com.example.redisdemo.entity.User;
import com.example.redisdemo.lock.RedisDistributedLock;
import com.example.redisdemo.service.AdvancedService;
import com.example.redisdemo.service.CacheService;
import com.example.redisdemo.service.CollectionStructureService;
import com.example.redisdemo.service.StringStructureService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 直连本地 Redis 的集成测试：验证所有能力与序列化正确性。
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class RedisIntegrationTest {

    @Autowired private StringRedisTemplate stringRedisTemplate;
    @Autowired private StringStructureService stringService;
    @Autowired private CollectionStructureService collService;
    @Autowired private AdvancedService advancedService;
    @Autowired private RedisDistributedLock lock;
    @Autowired private CacheService cacheService;

    @BeforeEach
    void cleanKeys() {
        // 每个测试前清空 ssd: 前缀的测试 key（不动 Redis 里的历史数据），保证可重复运行
        advancedService.cleanTestKeys();
    }

    @Test @Order(1)
    void redisConnectivity() {
        String pong = stringRedisTemplate.execute((org.springframework.data.redis.core.RedisCallback<String>) connection ->
                connection.ping());
        assertEquals("PONG", pong);
    }

    @Test @Order(2)
    void stringTtlAndAtomic() {
        stringService.setWithTtl("t1", "hello", 60);
        assertEquals("hello", stringService.rawValueOrNull("t1"));
        assertTrue(stringService.ttl("t1") > 0 && stringService.ttl("t1") <= 60);

        Long base = stringService.incr("counter:test");
        assertEquals(base + 1, stringService.incr("counter:test"));
    }

    @Test @Order(3)
    void objectSerializationRoundTrip() {
        Object obj = stringService.saveObject(99L, "序列化测试", 33);
        assertNotNull(obj);
        assertTrue(obj.toString().contains("序列化测试"));
        // 用 StringRedisTemplate 读到的是 JSON 文本（带 @class 类型信息）
        String raw = stringService.rawValue(99L);
        assertNotNull(raw);
        assertTrue(raw.contains("@class"), "GenericJackson 应写入类型信息，raw=" + raw);
    }

    @Test @Order(4)
    void fiveDataStructures() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "Alice");
        assertEquals("Alice", collService.hashPutAll("h1", fields).get("name"));
        assertEquals(1L, collService.hashIncrement("h1", "age", 1));

        collService.listPush("l1", "a", "b", "c");
        assertEquals(3, collService.listRange("l1", 0, -1).size());
        assertEquals("a", collService.listPop("l1"));

        collService.setAdd("setA", "a", "b", "c");
        collService.setAdd("setB", "b", "c", "d");
        assertEquals(3, collService.setMembers("setA").size());
        assertEquals(2, collService.setIntersect("setA", "setB").size());

        collService.zsetAdd("rank", "Alice", 100);
        collService.zsetAdd("rank", "Bob", 200);
        List<String> top = new ArrayList<>(collService.zsetTop("rank", 1));
        assertEquals("Bob", top.get(0), "ZSet 按 score 倒序");
    }

    @Test @Order(5)
    void pipelineFasterThanNaive() {
        int n = 300;
        long naive = advancedService.naiveSet(n);
        long pipeline = advancedService.pipelineSet(n);
        assertTrue(pipeline < naive, "Pipeline(" + pipeline + "ms) 应快于逐条(" + naive + "ms)");
    }

    @Test @Order(6)
    void transactionAndLua() {
        List<Object> txResult = advancedService.transaction();
        assertNotNull(txResult);
        assertEquals(3, txResult.size());

        advancedService.luaInit("k", "old");
        assertEquals(1L, advancedService.luaCompareAndSet("k", "old", "new"));
        assertEquals("new", advancedService.luaGet("k"));
        assertEquals(0L, advancedService.luaCompareAndSet("k", "old", "x"), "值已变，CAS 应失败");
    }

    @Test @Order(7)
    void distributedLock() {
        Map<String, Object> r = lock.demoLockLifeCycle("test-lock");
        assertEquals("OK", r.get("firstTry"));
        assertEquals("FAIL(expected)", r.get("secondTry(should fail)"));
        assertEquals(true, r.get("unlockFirst"));
        assertEquals("OK", r.get("thirdTryAfterUnlock"));
    }

    @Test @Order(8)
    void cacheAbstract() {
        cacheService.resetDbQueryCount();
        cacheService.clearAll();
        User u1 = cacheService.getUserFromDb(7L);
        User u2 = cacheService.getUserFromDb(7L);
        assertEquals(u1.getName(), u2.getName());
        assertEquals(1, cacheService.getDbQueryCount(), "第二次应命中缓存，DB 只查一次");

        cacheService.evictUser(7L);
        cacheService.getUserFromDb(7L);
        assertEquals(2, cacheService.getDbQueryCount(), "失效后应重新查 DB");
    }
}
