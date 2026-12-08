package com.diagramio.api.collaboration;

import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_CALLER;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_DIAGRAM_ID;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_IDENTITY;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.ATTR_SHARE_TOKEN;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.FRAME_AWARENESS;
import static com.diagramio.api.collaboration.CollaborationWsProtocol.FRAME_CRDT_UPDATE;

import com.diagramio.domain.access.Caller;
import com.diagramio.domain.collaboration.CollaborationBroker;
import com.diagramio.domain.collaboration.CollaborationMessage;
import com.diagramio.domain.collaboration.CollaborationService;
import com.diagramio.domain.collaboration.CollaboratorIdentity;
import com.diagramio.domain.collaboration.CrdtUpdate;
import com.diagramio.domain.exception.DiagramNotFoundException;
import com.diagramio.domain.exception.ForbiddenException;
import com.diagramio.domain.exception.UnauthorizedException;
import com.diagramio.domain.share.ShareService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/**
 * WebSocket handler cho cộng tác thời gian thực trên từng sơ đồ ({@code /api/v1/ws/diagrams/{diagramId}}).
 *
 * <p>Mỗi sơ đồ có một phòng (room) cục bộ trên bản app này; đồng thời mọi thay đổi CRDT, awareness và
 * sự kiện vào/ra phòng đều được phát lên {@link CollaborationBroker} (in-memory hoặc Redis Pub/Sub)
 * để các bản app khác chuyển tiếp cho phiên WebSocket của chúng.
 */
public class DiagramCollaborationWebSocketHandler extends AbstractWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(DiagramCollaborationWebSocketHandler.class);
    private static final int SEND_TIME_LIMIT_MS = 10_000;
    private static final int SEND_BUFFER_LIMIT_BYTES = 4 * 1024 * 1024;

    private final CollaborationService collaborationService;
    private final ShareService shareService;
    private final CollaborationBroker broker;
    private final ObjectMapper objectMapper;

    /** diagramId -> (clientId -> ConnectedClient) trên bản app hiện tại. */
    private final Map<UUID, Map<String, ConnectedClient>> rooms = new ConcurrentHashMap<>();

    public DiagramCollaborationWebSocketHandler(
            CollaborationService collaborationService,
            ShareService shareService,
            CollaborationBroker broker,
            ObjectMapper objectMapper) {
        this.collaborationService = collaborationService;
        this.shareService = shareService;
        this.broker = broker;
        this.objectMapper = objectMapper;
        this.broker.setMessageListener(this::handleRemoteMessage);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession rawSession) throws Exception {
        UUID diagramId = (UUID) rawSession.getAttributes().get(ATTR_DIAGRAM_ID);
        Caller caller = (Caller) rawSession.getAttributes().get(ATTR_CALLER);
        CollaboratorIdentity identity = (CollaboratorIdentity) rawSession.getAttributes().get(ATTR_IDENTITY);
        String shareToken = (String) rawSession.getAttributes().get(ATTR_SHARE_TOKEN);

        if (diagramId == null || caller == null || identity == null) {
            rawSession.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        WebSocketSession safeSession = new ConcurrentWebSocketSessionDecorator(
                rawSession, SEND_TIME_LIMIT_MS, SEND_BUFFER_LIMIT_BYTES);
        ConnectedClient client = new ConnectedClient(safeSession, caller, identity, shareToken);

        Map<String, ConnectedClient> room = rooms.computeIfAbsent(diagramId, id -> {
            broker.subscribe(id);
            return new ConcurrentHashMap<>();
        });
        room.put(identity.clientId(), client);

        List<CollaboratorIdentity> participants = room.values().stream()
                .map(ConnectedClient::identity)
                .toList();
        sendJson(safeSession, CollaborationWsProtocol.WelcomeEvent.of(diagramId, identity, participants));

        List<CrdtUpdate> history = collaborationService.loadHistory(diagramId, caller);
        for (CrdtUpdate update : history) {
            sendBinary(safeSession, CollaborationWsProtocol.encodeBinaryFrame(FRAME_CRDT_UPDATE, update.payload()));
        }

        CollaborationWsProtocol.ParticipantEvent joinedEvent =
                CollaborationWsProtocol.ParticipantEvent.joined(diagramId, identity);
        broadcastJsonLocally(diagramId, identity.clientId(), joinedEvent);
        broker.publish(CollaborationMessage.participantJoined(broker.instanceId(), diagramId, identity));
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession rawSession, BinaryMessage message) throws Exception {
        UUID diagramId = (UUID) rawSession.getAttributes().get(ATTR_DIAGRAM_ID);
        CollaboratorIdentity identity = (CollaboratorIdentity) rawSession.getAttributes().get(ATTR_IDENTITY);
        if (diagramId == null || identity == null) {
            return;
        }

        Map<String, ConnectedClient> room = rooms.get(diagramId);
        ConnectedClient client = room != null ? room.get(identity.clientId()) : null;
        if (client == null) {
            return;
        }

        ByteBuffer buffer = message.getPayload();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);

        if (bytes.length < 2) {
            sendJson(client.session(), CollaborationWsProtocol.ErrorEvent.of(
                    400, "Binary frame must include a 1-byte type prefix and non-empty payload"));
            return;
        }

        byte frameType = bytes[0];
        byte[] payload = Arrays.copyOfRange(bytes, 1, bytes.length);

        if (frameType == FRAME_CRDT_UPDATE) {
            handleCrdtUpdate(diagramId, client, payload);
        } else if (frameType == FRAME_AWARENESS) {
            broadcastBinaryLocally(diagramId, identity.clientId(), bytes);
            broker.publish(CollaborationMessage.awareness(
                    broker.instanceId(), diagramId, identity.clientId(), payload));
        } else {
            sendJson(client.session(), CollaborationWsProtocol.ErrorEvent.of(
                    400, "Unsupported binary frame type: " + frameType));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession rawSession, CloseStatus status) {
        UUID diagramId = (UUID) rawSession.getAttributes().get(ATTR_DIAGRAM_ID);
        CollaboratorIdentity identity = (CollaboratorIdentity) rawSession.getAttributes().get(ATTR_IDENTITY);
        if (diagramId == null || identity == null) {
            return;
        }

        Map<String, ConnectedClient> room = rooms.get(diagramId);
        if (room != null) {
            room.remove(identity.clientId());
            if (room.isEmpty() && rooms.remove(diagramId, room)) {
                broker.unsubscribe(diagramId);
            }
        }

        CollaborationWsProtocol.ParticipantEvent leftEvent =
                CollaborationWsProtocol.ParticipantEvent.left(diagramId, identity);
        broadcastJsonLocally(diagramId, identity.clientId(), leftEvent);
        broker.publish(CollaborationMessage.participantLeft(broker.instanceId(), diagramId, identity));
    }

    private void handleCrdtUpdate(UUID diagramId, ConnectedClient client, byte[] payload) {
        Caller effectiveCaller = resolveCurrentCaller(client);
        try {
            collaborationService.recordUpdate(diagramId, effectiveCaller, payload);
        } catch (UnauthorizedException e) {
            sendJson(client.session(), CollaborationWsProtocol.ErrorEvent.of(401, e.getMessage()));
            return;
        } catch (ForbiddenException e) {
            sendJson(client.session(), CollaborationWsProtocol.ErrorEvent.of(403, e.getMessage()));
            return;
        } catch (DiagramNotFoundException e) {
            sendJson(client.session(), CollaborationWsProtocol.ErrorEvent.of(404, e.getMessage()));
            return;
        } catch (IllegalArgumentException e) {
            sendJson(client.session(), CollaborationWsProtocol.ErrorEvent.of(400, e.getMessage()));
            return;
        }

        byte[] framed = CollaborationWsProtocol.encodeBinaryFrame(FRAME_CRDT_UPDATE, payload);
        broadcastBinaryLocally(diagramId, client.identity().clientId(), framed);
        broker.publish(CollaborationMessage.crdtUpdate(
                broker.instanceId(), diagramId, client.identity().clientId(), payload));
    }

    /**
     * Nếu phiên dùng share token, kiểm tra lại trạng thái token để thu hồi link có hiệu lực ngay lập tức
     * ngay cả trên kết nối WebSocket đang mở.
     */
    private Caller resolveCurrentCaller(ConnectedClient client) {
        String shareToken = client.shareToken();
        if (shareToken == null || shareToken.isBlank()) {
            return client.caller();
        }
        return shareService.resolveShareToken(shareToken)
                .map(share -> new Caller(client.caller().userId(), share.sharedDiagramId(), share.shareRole()))
                .orElseGet(() -> client.caller().userId() != null
                        ? Caller.user(client.caller().userId())
                        : Caller.anonymous());
    }

    /** Nhận thông điệp đồng bộ từ các bản app khác qua Redis Pub/Sub và đẩy xuống các phiên cục bộ. */
    private void handleRemoteMessage(CollaborationMessage message) {
        UUID diagramId = message.diagramId();
        switch (message.type()) {
            case CRDT_UPDATE -> {
                if (message.binaryPayload() != null) {
                    byte[] framed = CollaborationWsProtocol.encodeBinaryFrame(
                            FRAME_CRDT_UPDATE, message.binaryPayload());
                    broadcastBinaryLocally(diagramId, message.senderClientId(), framed);
                }
            }
            case AWARENESS -> {
                if (message.binaryPayload() != null) {
                    byte[] framed = CollaborationWsProtocol.encodeBinaryFrame(
                            FRAME_AWARENESS, message.binaryPayload());
                    broadcastBinaryLocally(diagramId, message.senderClientId(), framed);
                }
            }
            case PARTICIPANT_JOINED -> {
                if (message.participant() != null) {
                    broadcastJsonLocally(diagramId, message.senderClientId(),
                            CollaborationWsProtocol.ParticipantEvent.joined(diagramId, message.participant()));
                }
            }
            case PARTICIPANT_LEFT -> {
                if (message.participant() != null) {
                    broadcastJsonLocally(diagramId, message.senderClientId(),
                            CollaborationWsProtocol.ParticipantEvent.left(diagramId, message.participant()));
                }
            }
        }
    }

    private void broadcastBinaryLocally(UUID diagramId, String excludeClientId, byte[] framedBytes) {
        Map<String, ConnectedClient> room = rooms.get(diagramId);
        if (room == null) {
            return;
        }
        for (ConnectedClient target : room.values()) {
            if (!target.identity().clientId().equals(excludeClientId)) {
                sendBinary(target.session(), framedBytes);
            }
        }
    }

    private void broadcastJsonLocally(UUID diagramId, String excludeClientId, Object payload) {
        Map<String, ConnectedClient> room = rooms.get(diagramId);
        if (room == null) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("Failed to serialize collaboration event: {}", e.getMessage());
            return;
        }
        TextMessage textMessage = new TextMessage(json);
        for (ConnectedClient target : room.values()) {
            if (!target.identity().clientId().equals(excludeClientId)) {
                sendText(target.session(), textMessage);
            }
        }
    }

    private void sendBinary(WebSocketSession session, byte[] data) {
        if (!session.isOpen()) {
            return;
        }
        try {
            session.sendMessage(new BinaryMessage(data));
        } catch (IOException e) {
            log.debug("Failed to send binary message to session {}: {}", session.getId(), e.getMessage());
        }
    }

    private void sendJson(WebSocketSession session, Object payload) {
        if (!session.isOpen()) {
            return;
        }
        try {
            sendText(session, new TextMessage(objectMapper.writeValueAsString(payload)));
        } catch (Exception e) {
            log.debug("Failed to serialize JSON event: {}", e.getMessage());
        }
    }

    private void sendText(WebSocketSession session, TextMessage message) {
        if (!session.isOpen()) {
            return;
        }
        try {
            session.sendMessage(message);
        } catch (IOException e) {
            log.debug("Failed to send text message to session {}: {}", session.getId(), e.getMessage());
        }
    }

    private record ConnectedClient(
            WebSocketSession session,
            Caller caller,
            CollaboratorIdentity identity,
            String shareToken
    ) {
    }
}

