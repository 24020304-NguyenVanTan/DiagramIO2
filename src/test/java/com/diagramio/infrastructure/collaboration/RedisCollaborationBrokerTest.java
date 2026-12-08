package com.diagramio.infrastructure.collaboration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.diagramio.domain.collaboration.CollaborationMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

class RedisCollaborationBrokerTest {

    private StringRedisTemplate redisTemplate;
    private RedisMessageListenerContainer container;
    private ObjectMapper objectMapper;
    private RedisCollaborationBroker broker;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        container = mock(RedisMessageListenerContainer.class);
        objectMapper = new ObjectMapper();
        broker = new RedisCollaborationBroker("app-instance-1", redisTemplate, container, objectMapper);
    }

    @Test
    void subscribeAndUnsubscribeManageDiagramChannelTopic() {
        UUID diagramId = UUID.randomUUID();
        ChannelTopic expectedTopic = new ChannelTopic("diagram:collab:" + diagramId);

        broker.subscribe(diagramId);
        verify(container).addMessageListener(broker, expectedTopic);

        broker.unsubscribe(diagramId);
        verify(container).removeMessageListener(broker, expectedTopic);
    }

    @Test
    void publishSendsSerializedMessageToDiagramChannel() throws Exception {
        UUID diagramId = UUID.randomUUID();
        CollaborationMessage msg = CollaborationMessage.crdtUpdate(
                "app-instance-1", diagramId, "client-a", new byte[]{7, 8, 9});

        broker.publish(msg);

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(redisTemplate).convertAndSend(eq("diagram:collab:" + diagramId), jsonCaptor.capture());

        CollaborationMessage decoded = objectMapper.readValue(jsonCaptor.getValue(), CollaborationMessage.class);
        assertThat(decoded.originInstanceId()).isEqualTo("app-instance-1");
        assertThat(decoded.diagramId()).isEqualTo(diagramId);
        assertThat(decoded.binaryPayload()).containsExactly(7, 8, 9);
    }

    @Test
    void onMessageDeliversRemoteInstanceMessageAndIgnoresOwnEcho() throws Exception {
        UUID diagramId = UUID.randomUUID();
        List<CollaborationMessage> received = new ArrayList<>();
        broker.setMessageListener(received::add);

        CollaborationMessage ownEcho = CollaborationMessage.crdtUpdate(
                "app-instance-1", diagramId, "client-a", new byte[]{1});
        CollaborationMessage fromOtherInstance = CollaborationMessage.crdtUpdate(
                "app-instance-2", diagramId, "client-b", new byte[]{2, 3});

        byte[] channelBytes = RedisCollaborationBroker.channelFor(diagramId).getBytes(StandardCharsets.UTF_8);
        broker.onMessage(new DefaultMessage(channelBytes, objectMapper.writeValueAsBytes(ownEcho)), null);
        broker.onMessage(new DefaultMessage(channelBytes, objectMapper.writeValueAsBytes(fromOtherInstance)), null);

        assertThat(received).hasSize(1);
        assertThat(received.get(0).originInstanceId()).isEqualTo("app-instance-2");
        assertThat(received.get(0).binaryPayload()).containsExactly(2, 3);
    }
}

