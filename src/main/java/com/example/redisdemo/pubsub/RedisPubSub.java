package com.example.redisdemo.pubsub;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.listener.adapter.MessageListenerAdapter;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Redis 发布订阅：轻量消息通道（注意：Pub/Sub 消息不持久化，离线订阅者收不到）。
 */
@Component
public class RedisPubSub {

    public static final String TOPIC = "ssd:channel:demo";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /** 内存记录收到的消息，供 HTTP 接口验证 */
    private final List<String> received = new CopyOnWriteArrayList<>();

    public String publish(String message) {
        stringRedisTemplate.convertAndSend(TOPIC, message);
        return "published:" + message;
    }

    public List<String> getReceived() {
        return received;
    }

    public void clearReceived() {
        received.clear();
    }

    @Bean
    public ChannelTopic channelTopic() {
        return new ChannelTopic(TOPIC);
    }

    @Bean
    public RedisMessageListenerContainer listenerContainer(
            org.springframework.data.redis.connection.RedisConnectionFactory factory,
            MessageListenerAdapter adapter, ChannelTopic topic) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(adapter, topic);
        return container;
    }

    @Bean
    public MessageListenerAdapter messageListenerAdapter(RedisPubSub pubSub) {
        // 适配器把消息体转成 String，回调 listener 的 onMessage 方法
        return new MessageListenerAdapter(new MessageListener() {
            @Override
            public void onMessage(Message message, byte[] pattern) {
                String body = new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8);
                pubSub.getReceived().add(body);
            }
        });
    }
}
