package com.diagramio.api.collaboration;

import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_CALLER;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_DIAGRAM_ID;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_IDENTITY;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_SHARE_TOKEN;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.FRAME_AWARENESS;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.FRAME_CRDT_UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.diagramio.domain.access.Caller;
import com.diagramio.domain.access.ShareRole;
import com.diagramio.domain.collaboration.CollaborationBroker;
import com.diagramio.domain.collaboration.CollaborationMessage;
import com.diagramio.domain.collaboration.CollaborationService;
import com.diagramio.domain.collaboration.CollaboratorIdentity;
import com.diagramio.domain.collaboration.CollaboratorRole;
import com.diagramio.domain.collaboration.CrdtUpdate;
import com.diagramio.domain.exception.ForbiddenException;
import com.diagramio.domain.share.ShareService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

class DiagramCollaborationWebSocketHandlerTest {

    private CollaborationService collaborationService;
    private ShareService shareService;
    private FakeBroker broker;
    private DiagramCollaborationWebSocketHandler handler;
    private UUID diagramId;

    @BeforeEach
    void setUp() {
        collaborationService = mock(CollaborationService.class);
        shareService = mock(ShareService.class);
        broker = new FakeBroker("instance-1");
        handler = new DiagramCollaborationWebSocketHandler(
                collaborationService, shareService, broker, new ObjectMapper());
        diagramId = UUID.randomUUID();
    }

    @Test
    void broadcastsCrdtUpdateLocallyAndPublishesToBroker() throws Exception {
        UUID ownerId = UUID.randomUUID();
        Caller ownerCaller = Caller.user(ownerId);
        Caller editorCaller = Caller.shareToken(diagramId, ShareRole.EDIT);

        CollaboratorIdentity ownerIdObj = new CollaboratorIdentity("c1", ownerId, "owner", false, CollaboratorRole.OWNER);
        CollaboratorIdentity guestIdObj = new CollaboratorIdentity("c2", null, "Guest-c2", true, CollaboratorRole.EDITOR);

        WebSocketSession s1 = mockSession("s1", diagramId, ownerCaller, ownerIdObj, null);
        WebSocketSession s2 = mockSession("s2", diagramId, editorCaller, guestIdObj, "share-tok");

        when(collaborationService.loadHistory(eq(diagramId), any())).thenReturn(List.of());
        when(collaborationService.recordUpdate(eq(diagramId), eq(ownerCaller), any()))
                .thenReturn(new CrdtUpdate(1L, diagramId, new byte[]{42, 43}, ownerId, Instant.now()));

        handler.afterConnectionEstablished(s1);
        handler.afterConnectionEstablished(s2);

        byte[] frame = CollaborationWsProtocol.encodeBinaryFrame(FRAME_CRDT_UPDATE, new byte[]{42, 43});
        handler.handleBinaryMessage(s1, new BinaryMessage(frame));

        ArgumentCaptor<WebSocketMessage<?>> s2Captor = ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(s2, org.mockito.Mockito.atLeastOnce()).sendMessage(s2Captor.capture());

        boolean receivedBinary = s2Captor.getAllValues().stream()
                .filter(BinaryMessage.class::isInstance)
                .map(BinaryMessage.class::cast)
                .anyMatch(m -> m.getPayload().array()[0] == FRAME_CRDT_UPDATE && m.getPayload().array()[1] == 42);
        assertThat(receivedBinary).isTrue();
        assertThat(broker.published).anyMatch(m -> m.type() == CollaborationMessage.Type.CRDT_UPDATE);
    }

    @Test
    void forwardsRemoteBrokerMessageFromAnotherInstanceToLocalSession() throws Exception {
        UUID ownerId = UUID.randomUUID();
        CollaboratorIdentity ownerIdentity = new CollaboratorIdentity("c1", ownerId, "owner", false, CollaboratorRole.OWNER);
        WebSocketSession s1 = mockSession("s1", diagramId, Caller.user(ownerId), ownerIdentity, null);
        when(collaborationService.loadHistory(eq(diagramId), any())).thenReturn(List.of());

        handler.afterConnectionEstablished(s1);

        // Giả lập bản app-2 đẩy gói tin CRDT qua Redis Pub/Sub
        broker.simulateRemoteMessage(CollaborationMessage.crdtUpdate(
                "instance-2", diagramId, "remote-client", new byte[]{99, 100}));

        ArgumentCaptor<WebSocketMessage<?>> captor = ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(s1, org.mockito.Mockito.atLeastOnce()).sendMessage(captor.capture());
        boolean receivedRemote = captor.getAllValues().stream()
                .filter(BinaryMessage.class::isInstance)
                .map(BinaryMessage.class::cast)
                .anyMatch(m -> m.getPayload().array()[0] == FRAME_CRDT_UPDATE && m.getPayload().array()[1] == 99);
        assertThat(receivedRemote).isTrue();
    }

    @Test
    void viewerSendingCrdtUpdateReceivesErrorAndDoesNotPublish() throws Exception {
        Caller viewerCaller = Caller.shareToken(diagramId, ShareRole.VIEW);
        CollaboratorIdentity viewerId = new CollaboratorIdentity("v1", null, "Guest-v1", true, CollaboratorRole.VIEWER);
        WebSocketSession s1 = mockSession("s1", diagramId, viewerCaller, viewerId, "view-tok");

        when(collaborationService.loadHistory(eq(diagramId), any())).thenReturn(List.of());
        when(shareService.resolveShareToken("view-tok")).thenReturn(Optional.of(viewerCaller));
        when(collaborationService.recordUpdate(eq(diagramId), eq(viewerCaller), any()))
                .thenThrow(new ForbiddenException("Edit permission required"));

        handler.afterConnectionEstablished(s1);
        broker.published.clear();

        byte[] frame = CollaborationWsProtocol.encodeBinaryFrame(FRAME_CRDT_UPDATE, new byte[]{1, 2});
        handler.handleBinaryMessage(s1, new BinaryMessage(frame));

        ArgumentCaptor<WebSocketMessage<?>> captor = ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(s1, org.mockito.Mockito.atLeastOnce()).sendMessage(captor.capture());
        boolean received403 = captor.getAllValues().stream()
                .filter(TextMessage.class::isInstance)
                .map(m -> ((TextMessage) m).getPayload())
                .anyMatch(json -> json.contains("\"type\":\"ERROR\"") && json.contains("\"status\":403"));
        assertThat(received403).isTrue();
        assertThat(broker.published).isEmpty();
    }

    @Test
    void awarenessFrameIsRelayedWithoutPersistingToDatabase() throws Exception {
        Caller viewerCaller = Caller.anonymous();
        CollaboratorIdentity viewerId = new CollaboratorIdentity("v1", null, "Guest-v1", true, CollaboratorRole.VIEWER);
        WebSocketSession s1 = mockSession("s1", diagramId, viewerCaller, viewerId, null);
        when(collaborationService.loadHistory(eq(diagramId), any())).thenReturn(List.of());

        handler.afterConnectionEstablished(s1);
        byte[] awareness = CollaborationWsProtocol.encodeBinaryFrame(FRAME_AWARENESS, new byte[]{5, 6});
        handler.handleBinaryMessage(s1, new BinaryMessage(awareness));

        verify(collaborationService, never()).recordUpdate(any(), any(), any());
        assertThat(broker.published).anyMatch(m -> m.type() == CollaborationMessage.Type.AWARENESS);

        handler.afterConnectionClosed(s1, CloseStatus.NORMAL);
        assertThat(broker.unsubscribedDiagrams).contains(diagramId);
    }

    private static WebSocketSession mockSession(
            String sessionId, UUID diagramId, Caller caller, CollaboratorIdentity identity, String shareToken) {
        WebSocketSession session = mock(WebSocketSession.class);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put(ATTR_DIAGRAM_ID, diagramId);
        attrs.put(ATTR_CALLER, caller);
        attrs.put(ATTR_IDENTITY, identity);
        if (shareToken != null) {
            attrs.put(ATTR_SHARE_TOKEN, shareToken);
        }
        when(session.getId()).thenReturn(sessionId);
        when(session.getAttributes()).thenReturn(attrs);
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    private static final class FakeBroker implements CollaborationBroker {
        private final String instanceId;
        private Consumer<CollaborationMessage> listener;
        final List<CollaborationMessage> published = new ArrayList<>();
        final List<UUID> subscribedDiagrams = new ArrayList<>();
        final List<UUID> unsubscribedDiagrams = new ArrayList<>();

        FakeBroker(String instanceId) {
            this.instanceId = instanceId;
        }

        @Override
        public String instanceId() {
            return instanceId;
        }

        @Override
        public void setMessageListener(Consumer<CollaborationMessage> listener) {
            this.listener = listener;
        }

        @Override
        public void subscribe(UUID diagramId) {
            subscribedDiagrams.add(diagramId);
        }

        @Override
        public void unsubscribe(UUID diagramId) {
            unsubscribedDiagrams.add(diagramId);
        }

        @Override
        public void publish(CollaborationMessage message) {
            published.add(message);
        }

        void simulateRemoteMessage(CollaborationMessage message) {
            if (listener != null) {
                listener.accept(message);
            }
        }
    }
}

