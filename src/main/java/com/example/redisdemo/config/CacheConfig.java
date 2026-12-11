package com.example.redisdemo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CachingConfigurerSupport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;

/**
 * 【坑 3】RedisCacheManager 默认永不过期（TTL=0），缓存数据会永久留在 Redis，
 * 一旦数据更新而缓存没失效，就是永久脏数据。生产必须设 defaultCacheExpiration。
 *
 * 【坑 4】默认缓存 key 序列化也是 JDK 二进制，redis-cli 看不到明文；
 * 同时缓存 value 若用 JdkSerialization，对象改动会导致反序列化失败。统一改成 JSON。
 *
 * 本配置：key 用 String，value 用带类型的 JSON，统一 TTL。
 */
@Configuration
public class CacheConfig extends CachingConfigurerSupport {

    @Value("${app.cache.ttl-seconds:60}")
    private long ttlSeconds;

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory factory,
                                          GenericJackson2JsonRedisSerializer jsonSerializer) {
        RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofSeconds(ttlSeconds))                    // 统一过期时间
                .disableCachingNullValues()                                   // 不缓存 null，避免缓存穿透放大
                .serializeKeysWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(jsonSerializer))
                .prefixKeysWith("ssd:cache:");                               // 统一 key 前缀，与业务 key 隔离

        return RedisCacheManager.builder(factory)
                .cacheDefaults(config)
                .build();
    }
}
