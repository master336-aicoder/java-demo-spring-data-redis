package com.example.redisdemo.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;

/**
 * Hash / List / Set / ZSet 四大结构实战。
 */
@Service
public class CollectionStructureService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private static final String P = "ssd:coll:";

    // ---------- Hash：适合存对象字段，可单字段读写，比整个 JSON 更省带宽 ----------
    public Map<Object, Object> hashPutAll(String key, Map<String, String> fields) {
        stringRedisTemplate.opsForHash().putAll(P + "hash:" + key, fields);
        stringRedisTemplate.expire(P + "hash:" + key, Duration.ofMinutes(10));
        return stringRedisTemplate.opsForHash().entries(P + "hash:" + key);
    }

    public Object hashGet(String key, String field) {
        return stringRedisTemplate.opsForHash().get(P + "hash:" + key, field);
    }

    public Long hashIncrement(String key, String field, long delta) {
        return stringRedisTemplate.opsForHash().increment(P + "hash:" + key, field, delta);
    }

    // ---------- List：消息队列 / 最新列表。leftPush + rightPop = FIFO 队列 ----------
    public Long listPush(String key, String... values) {
        return stringRedisTemplate.opsForList().rightPushAll(P + "list:" + key, values);
    }

    public List<String> listRange(String key, long start, long end) {
        List<String> list = stringRedisTemplate.opsForList().range(P + "list:" + key, start, end);
        return list == null ? Collections.emptyList() : list;
    }

    public String listPop(String key) {
        return stringRedisTemplate.opsForList().leftPop(P + "list:" + key);
    }

    // ---------- Set：去重、交集并集（共同好友、标签） ----------
    public Long setAdd(String key, String... values) {
        return stringRedisTemplate.opsForSet().add(P + "set:" + key, values);
    }

    public Set<String> setMembers(String key) {
        Set<String> set = stringRedisTemplate.opsForSet().members(P + "set:" + key);
        return set == null ? Collections.emptySet() : set;
    }

    public Set<String> setIntersect(String key1, String key2) {
        Set<String> set = stringRedisTemplate.opsForSet()
                .intersect(P + "set:" + key1, P + "set:" + key2);
        return set == null ? Collections.emptySet() : set;
    }

    // ---------- ZSet：有序集合，排行榜 / 延迟队列 ----------
    public Boolean zsetAdd(String key, String member, double score) {
        return stringRedisTemplate.opsForZSet().add(P + "zset:" + key, member, score);
    }

    public Set<String> zsetTop(String key, int topN) {
        Set<String> set = stringRedisTemplate.opsForZSet()
                .reverseRange(P + "zset:" + key, 0, topN - 1);
        return set == null ? Collections.emptySet() : set;
    }

    public Set<String> zsetRangeByScore(String key, double min, double max) {
        Set<String> set = stringRedisTemplate.opsForZSet()
                .rangeByScore(P + "zset:" + key, min, max);
        return set == null ? Collections.emptySet() : set;
    }
}
