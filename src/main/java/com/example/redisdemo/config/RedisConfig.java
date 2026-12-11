package com.example.redisdemo.config;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * RedisTemplate 序列化配置。
 *
 * 【坑 1】默认 RedisTemplate 用 JdkSerializationRedisSerializer：
 *   - key 被序列化成不可读的二进制（redis-cli 看到 \xac\xed\x00\x05t\x00...）
 *   - 必须让对象实现 Serializable，否则 SerializationException
 *   - 跨语言无法读取
 * 解决：显式设置 key/value 序列化器。
 *
 * 【坑 2】Jackson2JsonRedisSerializer 不写类型信息（@class），
 *   反序列化复杂对象（尤其是泛型/嵌套）时会丢失类型，取出来是 LinkedHashMap → ClassCastException。
 *   GenericJackson2JsonRedisSerializer 会写入 @class，能还原类型，但 Redis 里会多存类型字段。
 *   本工程两种都演示：普通 POJO 用 GenericJackson2Json（安全），简单结构用 Jackson2Json。
 */
@Configuration
public class RedisConfig {

    /**
     * 通用 JSON 序列化器：带类型信息，能正确还原 POJO / List<POJO>。
     * 配置 JavaTimeModule 支持 LocalDateTime，避免 Java 8 时间序列化失败。
     */
    @Bean
    public GenericJackson2JsonRedisSerializer genericJsonSerializer() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.ANY);
        // 不启用 activateDefaultTyping 也可以：GenericJackson2JsonRedisSerializer 默认构造器会
        // 使用带类型的 ObjectMapper；这里自定义 mapper 时用一个额外构造器显式注入类型解析器。
        return new GenericJackson2JsonRedisSerializer(mapperWithDefaultTyping(mapper));
    }

    private ObjectMapper mapperWithDefaultTyping(ObjectMapper base) {
        // 兼容 Jackson 2.13（Boot 2.7.x）：activateDefaultTyping
        base.activateDefaultTyping(
                base.getPolymorphicTypeValidator(),
                ObjectMapper.DefaultTyping.NON_FINAL,
                com.fasterxml.jackson.annotation.JsonTypeInfo.As.PROPERTY);
        return base;
    }

    /**
     * 业务用 RedisTemplate<String,Object>：
     *   key   → StringRedisSerializer（可读）
     *   value → GenericJackson2JsonRedisSerializer（带类型，能还原对象）
     */
    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory,
                                                        GenericJackson2JsonRedisSerializer jsonSerializer) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        RedisSerializer<String> stringSerializer = new StringRedisSerializer();
        template.setKeySerializer(stringSerializer);
        template.setHashKeySerializer(stringSerializer);
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);
        template.afterPropertiesSet();
        return template;
    }
}
