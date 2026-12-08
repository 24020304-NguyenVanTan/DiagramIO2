package com.diagramio.infrastructure.collaboration;

import com.diagramio.domain.collaboration.CollaborationBroker;
import com.diagramio.domain.collaboration.CollaborationMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Broker đồng bộ nhiều bản app qua Redis Pub/Sub.
 * Mỗi sơ đồ dùng một kênh riêng {@code diagram:collab:<diagramId>}. Bản app chỉ subscribe kênh
 * của những sơ đồ đang có người mở trên chính nó và tự bỏ qua thông điệp có {@code originInstanceId}
 * trùng với mình để tránh lặp tin.
 */
public class RedisCollaborationBroker implements CollaborationBroker, MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RedisCollaborationBroker.class);
    public static final String CHANNEL_PREFIX = "diagram:collab:";

    private final String instanceId;
    private final StringRedisTemplate redisTemplate;
    private final RedisMessageListenerContainer listenerContainer;
    private final ObjectMapper objectMapper;
    private final Map<UUID, ChannelTopic> subscribedTopics = new ConcurrentHashMap<>();
    private volatile Consumer<CollaborationMessage> messageListener;

    public RedisCollaborationBroker(
            StringRedisTemplate redisTemplate,
            RedisMessageListenerContainer listenerContainer,
            ObjectMapper objectMapper) {
        this(UUID.randomUUID().toString(), redisTemplate, listenerContainer, objectMapper);
    }

    public RedisCollaborationBroker(
            String instanceId,
            StringRedisTemplate redisTemplate,
            RedisMessageListenerContainer listenerContainer,
            ObjectMapper objectMapper) {
        this.instanceId = instanceId;
        this.redisTemplate = redisTemplate;
        this.listenerContainer = listenerContainer;
        this.objectMapper = objectMapper;
    }

    @Override
    public String instanceId() {
        return instanceId;
    }

    @Override
    public void setMessageListener(Consumer<CollaborationMessage> listener) {
        this.messageListener = listener;
    }

    @Override
    public void subscribe(UUID diagramId) {
        subscribedTopics.computeIfAbsent(diagramId, id -> {
            ChannelTopic topic = new ChannelTopic(channelFor(id));
            listenerContainer.addMessageListener(this, topic);
            return topic;
        });
    }

    @Override
    public void unsubscribe(UUID diagramId) {
        ChannelTopic topic = subscribedTopics.remove(diagramId);
        if (topic != null) {
            listenerContainer.removeMessageListener(this, topic);
        }
    }

    @Override
    public void publish(CollaborationMessage message) {
        try {
            String json = objectMapper.writeValueAsString(message);
            redisTemplate.convertAndSend(channelFor(message.diagramId()), json);
        } catch (Exception e) {
            log.warn("Failed to publish collaboration message for diagram {}: {}",
                    message.diagramId(), e.getMessage());
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        Consumer<CollaborationMessage> listener = this.messageListener;
        if (listener == null) {
            return;
        }
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            CollaborationMessage decoded = objectMapper.readValue(json, CollaborationMessage.class);
            if (instanceId.equals(decoded.originInstanceId())) {
                return; // Chống lặp tin do chính bản app này phát ra
            }
            listener.accept(decoded);
        } catch (Exception e) {
            log.warn("Failed to decode collaboration message from Redis: {}", e.getMessage());
        }
    }

    public static String channelFor(UUID diagramId) {
        return CHANNEL_PREFIX + diagramId;
    }
}

