package com.example.redisdemo.controller;

import com.example.redisdemo.entity.User;
import com.example.redisdemo.lock.RedisDistributedLock;
import com.example.redisdemo.pubsub.RedisPubSub;
import com.example.redisdemo.service.AdvancedService;
import com.example.redisdemo.service.CacheService;
import com.example.redisdemo.service.CollectionStructureService;
import com.example.redisdemo.service.StringStructureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * HTTP 验证入口：覆盖所有 Redis 能力。
 */
@RestController
@RequestMapping("/api/redis")
public class RedisController {

    @Autowired private StringStructureService stringService;
    @Autowired private CollectionStructureService collService;
    @Autowired private AdvancedService advancedService;
    @Autowired private RedisDistributedLock lock;
    @Autowired private RedisPubSub pubSub;
    @Autowired private CacheService cacheService;

    // ---------- String / Key ----------
    @GetMapping("/string/set")
    public Map<String, Object> strSet(@RequestParam String key,
                                      @RequestParam String value,
                                      @RequestParam(defaultValue = "60") long ttl) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("get", stringService.setWithTtl(key, value, ttl));
        m.put("ttlSeconds", stringService.ttl(key));
        return m;
    }

    @GetMapping("/string/setnx")
    public Map<String, Object> strSetNx(@RequestParam String key, @RequestParam String value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("first", stringService.setIfAbsent(key + UUID.randomUUID(), value)); // 首次占位
        m.put("keySample", key);
        return m;
    }

    @GetMapping("/string/incr")
    public Long incr(@RequestParam(defaultValue = "demo") String key) {
        return stringService.incr(key);
    }

    @GetMapping("/string/object")
    public Map<String, Object> saveObject(@RequestParam(defaultValue = "1") Long id) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "com.example.redisdemo.service.StringStructureService$UserHolder");
        m.put("value", stringService.saveObject(id, "张三", 28));
        m.put("rawFromStringTemplate", stringService.rawValue(id));
        return m;
    }

    // ---------- 集合结构 ----------
    @GetMapping("/hash")
    public Map<Object, Object> hash(@RequestParam(defaultValue = "u1") String key) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "Alice");
        fields.put("age", "30");
        fields.put("city", "Beijing");
        return collService.hashPutAll(key, fields);
    }

    @GetMapping("/hash/incr")
    public Long hashIncr(@RequestParam(defaultValue = "u1") String key,
                         @RequestParam(defaultValue = "age") String field) {
        return collService.hashIncrement(key, field, 1);
    }

    @GetMapping("/list")
    public Map<String, Object> list(@RequestParam(defaultValue = "q1") String key) {
        collService.listPush(key, "a", "b", "c");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("range", collService.listRange(key, 0, -1));
        m.put("popped(FIFO)", collService.listPop(key));
        m.put("afterPop", collService.listRange(key, 0, -1));
        return m;
    }

    @GetMapping("/set")
    public Map<String, Object> setApi(@RequestParam(defaultValue = "s1") String key) {
        collService.setAdd(key, "a", "b", "c", "a"); // a 重复，Set 自动去重
        collService.setAdd("s2", "b", "c", "d");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("members", collService.setMembers(key));
        m.put("intersectWithS2", collService.setIntersect(key, "s2"));
        return m;
    }

    @GetMapping("/zset")
    public Map<String, Object> zset(@RequestParam(defaultValue = "rank") String key) {
        collService.zsetAdd(key, "Alice", 100);
        collService.zsetAdd(key, "Bob", 200);
        collService.zsetAdd(key, "Cindy", 150);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("top2", collService.zsetTop(key, 2));
        m.put("score100to180", collService.zsetRangeByScore(key, 100, 180));
        return m;
    }

    // ---------- 高级 ----------
    @GetMapping("/pipeline-vs-naive")
    public Map<String, Object> pipelineVsNaive(@RequestParam(defaultValue = "500") int count) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", count);
        m.put("naiveMs", advancedService.naiveSet(count));
        m.put("pipelineMs", advancedService.pipelineSet(count));
        return m;
    }

    @GetMapping("/transaction")
    public List<Object> transaction() {
        return advancedService.transaction();
    }

    @GetMapping("/lua")
    public Map<String, Object> lua(@RequestParam(defaultValue = "old") String expected,
                                   @RequestParam(defaultValue = "new") String newValue) {
        advancedService.luaInit("k", expected);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("compareAndSetResult", advancedService.luaCompareAndSet("k", expected, newValue));
        m.put("finalValue", advancedService.luaGet("k"));
        return m;
    }

    // ---------- 分布式锁 ----------
    @GetMapping("/lock")
    public Map<String, Object> lock(@RequestParam(defaultValue = "order-1") String key) {
        return lock.demoLockLifeCycle(key);
    }

    // ---------- 发布订阅 ----------
    @GetMapping("/pub")
    public Map<String, Object> pub(@RequestParam(defaultValue = "hello-redis") String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("subscribers", pubSub.publish(message));
        m.put("receivedEventually", pubSub.getReceived());
        return m;
    }

    @GetMapping("/pub/received")
    public List<String> received() {
        return pubSub.getReceived();
    }

    // ---------- 缓存 ----------
    @GetMapping("/cache/get")
    public Map<String, Object> cacheGet(@RequestParam(defaultValue = "1") Long id) {
        User user = cacheService.getUserFromDb(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("user", user);
        m.put("dbQueryCount", cacheService.getDbQueryCount());
        return m;
    }

    @GetMapping("/cache/evict")
    public Map<String, Object> cacheEvict(@RequestParam(defaultValue = "1") Long id) {
        cacheService.evictUser(id);
        cacheService.getUserFromDb(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dbQueryCountAfterEvict", cacheService.getDbQueryCount());
        return m;
    }

    @GetMapping("/cache/reset")
    public String cacheReset() {
        cacheService.resetDbQueryCount();
        cacheService.clearAll();
        return "ok";
    }

    // ---------- 清理 ----------
    @GetMapping("/clean")
    public Map<String, Object> clean() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("deletedSsdKeys", advancedService.cleanTestKeys());
        return m;
    }
}
