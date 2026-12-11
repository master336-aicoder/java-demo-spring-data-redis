package com.example.redisdemo.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 高级能力：Pipeline 批量 / 事务 / Lua 脚本。
 */
@Service
public class AdvancedService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private static final String P = "ssd:adv:";

    /**
     * 普通逐条写入：N 次网络往返（RTT），大量数据时慢。
     */
    public long naiveSet(int count) {
        long start = System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            stringRedisTemplate.opsForValue().set(P + "naive:" + i, "v" + i);
        }
        return System.currentTimeMillis() - start;
    }

    /**
     * Pipeline 批量写入：把多条命令打包，一次网络往返。
     * 【坑】Pipeline 不保证原子性，只是减少 RTT；要原子用事务或 Lua。
     */
    public long pipelineSet(int count) {
        long start = System.currentTimeMillis();
        stringRedisTemplate.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            for (int i = 0; i < count; i++) {
                connection.stringCommands().set(
                        (P + "pipe:" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        ("v" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return null; // executePipelined 会忽略回调返回值
        });
        return System.currentTimeMillis() - start;
    }

    /**
     * 事务：MULTI / EXEC。用 SessionCallback 保证同一连接。
     * 【坑】事务中的命令入队时不执行，EXEC 时才批量执行；watch 可实现乐观锁。
     */
    public List<Object> transaction() {
        return stringRedisTemplate.execute(new SessionCallback<List<Object>>() {
            @Override
            public <K, V> List<Object> execute(org.springframework.data.redis.core.RedisOperations<K, V> operations) {
                @SuppressWarnings("unchecked")
                org.springframework.data.redis.core.RedisOperations<String, String> ops =
                        (org.springframework.data.redis.core.RedisOperations<String, String>) operations;
                ops.multi();
                ops.opsForValue().set(P + "tx:a", "100");
                ops.opsForValue().increment(P + "tx:a", 1);
                ops.opsForValue().set(P + "tx:b", "done");
                return ops.exec();   // 返回每条命令的执行结果
            }
        });
    }

    /**
     * Lua 脚本：服务端原子执行，适合复杂条件更新（如限流、库存扣减）。
     * 相比事务：Lua 能在服务端做逻辑判断，事务只是批量执行。
     */
    public Long luaCompareAndSet(String key, String expected, String newValue) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText(
                "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                "  redis.call('set', KEYS[1], ARGV[2]); return 1 " +
                "else return 0 end");
        script.setResultType(Long.class);
        // 【坑 10】必须用 stringRedisTemplate 执行：若用 JSON 序列化的 redisTemplate，
        // ARGV 参数会被序列化成带引号的 JSON（如 "old" → "\"old\""），与 Redis 中裸字符串比较永远不等。
        return stringRedisTemplate.execute(script,
                Collections.singletonList(P + "lua:" + key), expected, newValue);
    }

    public String luaInit(String key, String value) {
        stringRedisTemplate.opsForValue().set(P + "lua:" + key, value);
        return stringRedisTemplate.opsForValue().get(P + "lua:" + key);
    }

    public String luaGet(String key) {
        return stringRedisTemplate.opsForValue().get(P + "lua:" + key);
    }

    /** 清空本工程前缀的测试 key（用 SCAN 而非 KEYS，避免阻塞；仅删 ssd: 前缀，不动历史数据） */
    public int cleanTestKeys() {
        final int[] deleted = {0};
        stringRedisTemplate.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            java.util.Set<byte[]> keys = new java.util.HashSet<>();
            org.springframework.data.redis.core.Cursor<byte[]> cursor = connection.scan(
                    org.springframework.data.redis.core.ScanOptions.scanOptions().match("ssd:*").count(100).build());
            while (cursor.hasNext()) {
                keys.add(cursor.next());
            }
            if (!keys.isEmpty()) {
                connection.del(keys.toArray(new byte[0][]));
            }
            deleted[0] = keys.size();
            return null;
        });
        return deleted[0];
    }
}
