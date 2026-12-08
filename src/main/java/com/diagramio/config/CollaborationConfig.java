package com.diagramio.config;

import com.diagramio.api.collaboration.DiagramCollaborationWebSocketHandler;
import com.diagramio.domain.access.DiagramAccess;
import com.diagramio.domain.collaboration.CollaborationBroker;
import com.diagramio.domain.collaboration.CollaborationService;
import com.diagramio.domain.collaboration.CrdtUpdateRepository;
import com.diagramio.domain.diagram.DiagramRepository;
import com.diagramio.domain.share.ShareService;
import com.diagramio.domain.user.UserRepository;
import com.diagramio.infrastructure.collaboration.InMemoryCollaborationBroker;
import com.diagramio.infrastructure.collaboration.RedisCollaborationBroker;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Lắp ghép các bean cộng tác thời gian thực:
 * - Mặc định ({@code collaboration.broker=in-memory}): chạy 1 bản app, không cần Redis.
 * - Khi bật {@code collaboration.broker=redis}: đồng bộ nhiều bản app qua Redis Pub/Sub.
 */
@Configuration
public class CollaborationConfig {

    @Bean
    public CollaborationService collaborationService(
            DiagramRepository diagramRepository,
            UserRepository userRepository,
            CrdtUpdateRepository crdtUpdateRepository) {
        return new CollaborationService(
                new DiagramAccess(diagramRepository), userRepository, crdtUpdateRepository);
    }

    @Bean
    @ConditionalOnProperty(name = "collaboration.broker", havingValue = "in-memory", matchIfMissing = true)
    public CollaborationBroker inMemoryCollaborationBroker() {
        return new InMemoryCollaborationBroker();
    }

    @Bean
    @ConditionalOnProperty(name = "collaboration.broker", havingValue = "redis")
    public RedisMessageListenerContainer collaborationRedisListenerContainer(
            RedisConnectionFactory connectionFactory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        return container;
    }

    @Bean
    @ConditionalOnProperty(name = "collaboration.broker", havingValue = "redis")
    public CollaborationBroker redisCollaborationBroker(
            StringRedisTemplate redisTemplate,
            RedisMessageListenerContainer collaborationRedisListenerContainer,
            ObjectMapper objectMapper) {
        return new RedisCollaborationBroker(redisTemplate, collaborationRedisListenerContainer, objectMapper);
    }

    @Bean
    public DiagramCollaborationWebSocketHandler diagramCollaborationWebSocketHandler(
            CollaborationService collaborationService,
            ShareService shareService,
            CollaborationBroker collaborationBroker,
            ObjectMapper objectMapper) {
        return new DiagramCollaborationWebSocketHandler(
                collaborationService, shareService, collaborationBroker, objectMapper);
    }
}

