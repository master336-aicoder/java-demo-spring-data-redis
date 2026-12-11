package com.example.redisdemo.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * String / Key 操作：RedisTemplate vs StringRedisTemplate 对比 + 过期策略 + 原子操作。
 */
@Service
public class StringStructureService {

    // StringRedisTemplate：key/value 都是 StringRedisSerializer，专用于字符串，redis-cli 可直接读
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    // RedisTemplate<String,Object>：value 用 JSON，能存对象
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    private static final String P = "ssd:str:";

    /** 普通 set/get，带过期时间（坑：不加过期时间的 key 会永久占用内存） */
    public String setWithTtl(String key, String value, long seconds) {
        stringRedisTemplate.opsForValue().set(P + key, value, Duration.ofSeconds(seconds));
        return stringRedisTemplate.opsForValue().get(P + key);
    }

    /** 查看剩余 TTL：-2=key 不存在，-1=永不过期 */
    public Long ttl(String key) {
        return stringRedisTemplate.getExpire(P + key, TimeUnit.SECONDS);
    }

    /** setIfAbsent = SET NX，分布式场景的原子占位（SETNX + EX 一条命令，避免两步非原子） */
    public Boolean setIfAbsent(String key, String value) {
        return stringRedisTemplate.opsForValue()
                .setIfAbsent(P + key, value, Duration.ofSeconds(30));
    }

    /** 数值自增：原子操作，计数器/限流的基石 */
    public Long incr(String key) {
        return stringRedisTemplate.opsForValue().increment(P + "counter:" + key);
    }

    /** 存对象：用 RedisTemplate（JSON 序列化），再取出来仍是 User 类型 */
    public Object saveObject(Long id, String name, int age) {
        UserHolder holder = new UserHolder(id, name, age);
        redisTemplate.opsForValue().set(P + "obj:" + id, holder, Duration.ofMinutes(10));
        return redisTemplate.opsForValue().get(P + "obj:" + id);
    }

    public String rawValue(Long id) {
        Object v = stringRedisTemplate.opsForValue().get(P + "obj:" + id);
        return v == null ? null : v.toString();   // 用 StringRedisTemplate 读 JSON 对象会看到原始文本
    }

    /** 读取字符串 key 的原始值（供测试断言） */
    public String rawValueOrNull(String key) {
        return stringRedisTemplate.opsForValue().get(P + key);
    }

    public Boolean delete(String key) {
        return stringRedisTemplate.delete(P + key);
    }

    /** 用于演示对象序列化的简单 POJO（静态内部类，反序列化需无参构造） */
    public static class UserHolder implements java.io.Serializable {
        private Long id;
        private String name;
        private Integer age;

        public UserHolder() { }
        public UserHolder(Long id, String name, Integer age) {
            this.id = id; this.name = name; this.age = age;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Integer getAge() { return age; }
        public void setAge(Integer age) { this.age = age; }
        @Override public String toString() {
            return "UserHolder{id=" + id + ", name='" + name + "', age=" + age + "}";
        }
    }
}
