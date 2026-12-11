package com.example.redisdemo.lock;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的分布式锁（生产级要点版）。
 *
 * 【坑 5】加锁与设过期时间必须是原子的：用 setIfAbsent(key, value, ttl)，
 *   不要先 setNx 再 expire——两步之间进程崩溃会导致锁永久不释放（死锁）。
 *
 * 【坑 6】解锁必须校验 value（线程唯一标识）：Del 之前先比对，
 *   否则 A 的锁过期后 B 加锁，A 解锁时误删了 B 的锁。
 *   比对 + 删除必须放在 Lua 里原子执行，不能用 GET + DEL 两步。
 */
@Component
public class RedisDistributedLock {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private static final String KEY_PREFIX = "ssd:lock:";

    // 安全释放锁的 Lua：value 匹配才删除
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then " +
            "  return redis.call('del', KEYS[1]) " +
            "else return 0 end", Long.class);

    /** 加锁：原子 SET NX EX，返回请求 id（解锁凭证） */
    public String tryLock(String businessKey, long expireSeconds) {
        String requestId = UUID.randomUUID().toString();
        Boolean ok = stringRedisTemplate.opsForValue().setIfAbsent(
                KEY_PREFIX + businessKey, requestId, expireSeconds, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(ok) ? requestId : null;
    }

    /** 解锁：Lua 原子校验 + 删除 */
    public boolean unlock(String businessKey, String requestId) {
        if (requestId == null) {
            return false;
        }
        Long result = stringRedisTemplate.execute(UNLOCK_SCRIPT,
                Collections.singletonList(KEY_PREFIX + businessKey), requestId);
        return Long.valueOf(1L).equals(result);
    }

    /**
     * 模拟业务临界区：演示同一把锁，第一个线程能拿到，第二个拿不到；
     * 释放后第三个又能拿到。
     */
    public java.util.Map<String, Object> demoLockLifeCycle(String businessKey) {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        String r1 = tryLock(businessKey, 30);
        result.put("firstTry", r1 == null ? "FAIL" : "OK");
        String r2 = tryLock(businessKey, 30);
        result.put("secondTry(should fail)", r2 == null ? "FAIL(expected)" : "OK(unexpected)");
        result.put("unlockFirst", unlock(businessKey, r1));
        String r3 = tryLock(businessKey, 30);
        result.put("thirdTryAfterUnlock", r3 == null ? "FAIL" : "OK");
        unlock(businessKey, r3); // 清理
        return result;
    }
}
