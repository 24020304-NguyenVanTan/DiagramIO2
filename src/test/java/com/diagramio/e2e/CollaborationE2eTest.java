package com.diagramio.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.diagramio.api.collaboration.CollaborationWsProtocol;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * E2E kiểm thử cộng tác thời gian thực qua WebSocket thật (CRDT nhị phân, danh tính khách,
 * phân quyền owner/editor/viewer, lưu & phát lại lịch sử CRDT, thu hồi link chia sẻ tức thời).
 */
class CollaborationE2eTest extends E2eTestBase {

    private static final HttpClient WS_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Test
    void handshakeEnforcesAuthenticationAndAuthorization() {
        Actor owner = registerAndLogin();
        Actor stranger = registerAndLogin();
        UUID diagramId = UUID.fromString(createDiagram(owner, "UML", "Private Collab").get("id").asText());

        // Khách ẩn danh mở sơ đồ riêng tư -> 401
        assertHandshakeFailsWithStatus(wsUri(diagramId, null), 401);

        // Người dùng khác không có link -> 403
        assertHandshakeFailsWithStatus(wsUri(diagramId, "token=" + stranger.accessToken()), 403);

        // Sơ đồ không tồn tại -> 404
        assertHandshakeFailsWithStatus(wsUri(UUID.randomUUID(), "token=" + owner.accessToken()), 404);
    }

    @Test
    void ownerAndGuestEditorSyncBinaryCrdtAndReplayHistoryToLateJoiner() throws Exception {
        Actor owner = registerAndLogin();
        UUID diagramId = UUID.fromString(createDiagram(owner, "ERD", "Realtime ERD").get("id").asText());

        // Tạo link edit và link view
        JsonNode editShare = post(API + "/diagrams/" + diagramId + "/shares")
                .as(owner).json(obj("role", "edit")).send().json();
        String editShareId = editShare.get("id").asText();
        String editToken = editShare.get("shareToken").asText();

        String viewToken = post(API + "/diagrams/" + diagramId + "/shares")
                .as(owner).json(obj("role", "view")).send().json().get("shareToken").asText();

        WsClient ownerWs = connect(wsUri(diagramId, "token=" + owner.accessToken()));
        WsClient guestEditorWs = connect(wsUri(diagramId, "shareToken=" + editToken));
        try {
            // 1. Cả hai nhận WELCOME với danh tính đúng
            JsonNode ownerWelcome = ownerWs.nextJson();
            assertThat(ownerWelcome.get("type").asText()).isEqualTo("WELCOME");
            assertThat(ownerWelcome.get("self").get("role").asText()).isEqualTo("OWNER");
            assertThat(ownerWelcome.get("self").get("guest").asBoolean()).isFalse();

            JsonNode guestWelcome = guestEditorWs.nextJson();
            assertThat(guestWelcome.get("type").asText()).isEqualTo("WELCOME");
            assertThat(guestWelcome.get("self").get("role").asText()).isEqualTo("EDITOR");
            assertThat(guestWelcome.get("self").get("guest").asBoolean()).isTrue();
            assertThat(guestWelcome.get("self").get("displayName").asText()).startsWith("Guest-");

            // Owner nhận thông báo PARTICIPANT_JOINED của khách
            JsonNode joinedEvent = ownerWs.nextJson();
            assertThat(joinedEvent.get("type").asText()).isEqualTo("PARTICIPANT_JOINED");
            assertThat(joinedEvent.get("participant").get("guest").asBoolean()).isTrue();

            // 2. Owner gửi gói tin CRDT nhị phân -> Guest nhận được ngay
            byte[] update1 = CollaborationWsProtocol.encodeBinaryFrame(
                    CollaborationWsProtocol.FRAME_CRDT_UPDATE, new byte[]{10, 20, 30});
            ownerWs.sendBinary(update1);
            assertThat(guestEditorWs.nextBinary()).containsExactly(update1);

            // 3. Guest Editor gửi gói tin CRDT nhị phân -> Owner nhận được ngay
            byte[] update2 = CollaborationWsProtocol.encodeBinaryFrame(
                    CollaborationWsProtocol.FRAME_CRDT_UPDATE, new byte[]{40, 50, 60});
            guestEditorWs.sendBinary(update2);
            assertThat(ownerWs.nextBinary()).containsExactly(update2);

            // 4. Người xem vào sau (link view) nhận đủ lịch sử 2 gói tin CRDT theo thứ tự
            WsClient viewerWs = connect(wsUri(diagramId, "shareToken=" + viewToken));
            try {
                JsonNode viewerWelcome = viewerWs.nextJson();
                assertThat(viewerWelcome.get("type").asText()).isEqualTo("WELCOME");
                assertThat(viewerWelcome.get("self").get("role").asText()).isEqualTo("VIEWER");

                assertThat(viewerWs.nextBinary()).containsExactly(update1);
                assertThat(viewerWs.nextBinary()).containsExactly(update2);

                // Viewer cố gửi gói CRDT sửa -> bị từ chối với ERROR 403
                viewerWs.sendBinary(CollaborationWsProtocol.encodeBinaryFrame(
                        CollaborationWsProtocol.FRAME_CRDT_UPDATE, new byte[]{99}));
                JsonNode viewerErr = viewerWs.nextJson();
                assertThat(viewerErr.get("type").asText()).isEqualTo("ERROR");
                assertThat(viewerErr.get("status").asInt()).isEqualTo(403);
            } finally {
                viewerWs.close();
            }

            // 5. Owner thu hồi link edit -> Guest Editor đang nối không thể sửa tiếp ngay lập tức
            Res revokeRes = delete(API + "/diagrams/" + diagramId + "/shares/" + editShareId).as(owner).send();
            assertThat(revokeRes.status()).isEqualTo(204);

            guestEditorWs.sendBinary(CollaborationWsProtocol.encodeBinaryFrame(
                    CollaborationWsProtocol.FRAME_CRDT_UPDATE, new byte[]{77, 88}));
            JsonNode revokedErr = guestEditorWs.nextJsonOfType("ERROR");
            assertThat(revokedErr.get("status").asInt()).isEqualTo(401);
        } finally {
            guestEditorWs.close();
            ownerWs.close();
        }
    }

    private URI wsUri(UUID diagramId, String query) {
        String base = "ws://localhost:" + port + API + "/ws/diagrams/" + diagramId;
        return URI.create(query == null ? base : base + "?" + query);
    }

    private void assertHandshakeFailsWithStatus(URI uri, int expectedStatus) {
        assertThatThrownBy(() -> WS_HTTP.newWebSocketBuilder()
                .buildAsync(uri, new WebSocket.Listener() {})
                .get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(WebSocketHandshakeException.class)
                .satisfies(ex -> {
                    WebSocketHandshakeException handshake = (WebSocketHandshakeException) ex.getCause();
                    assertThat(handshake.getResponse().statusCode()).isEqualTo(expectedStatus);
                });
    }

    private WsClient connect(URI uri) throws Exception {
        WsClient client = new WsClient();
        WebSocket ws = WS_HTTP.newWebSocketBuilder()
                .buildAsync(uri, client)
                .get(5, TimeUnit.SECONDS);
        client.bind(ws);
        return client;
    }

    private static final class WsClient implements WebSocket.Listener {
        private WebSocket webSocket;
        private final BlockingQueue<String> textQueue = new LinkedBlockingQueue<>();
        private final BlockingQueue<byte[]> binaryQueue = new LinkedBlockingQueue<>();
        private final StringBuilder textBuffer = new StringBuilder();

        void bind(WebSocket webSocket) {
            this.webSocket = webSocket;
        }

        void sendBinary(byte[] bytes) throws Exception {
            webSocket.sendBinary(ByteBuffer.wrap(bytes), true).get(5, TimeUnit.SECONDS);
        }

        JsonNode nextJson() throws Exception {
            String text = textQueue.poll(5, TimeUnit.SECONDS);
            assertThat(text).as("Expected text WebSocket frame").isNotNull();
            return JSON.readTree(text);
        }

        JsonNode nextJsonOfType(String expectedType) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                String text = textQueue.poll(500, TimeUnit.MILLISECONDS);
                if (text != null) {
                    JsonNode node = JSON.readTree(text);
                    if (expectedType.equals(node.path("type").asText())) {
                        return node;
                    }
                }
            }
            throw new AssertionError("Timed out waiting for event of type " + expectedType);
        }

        byte[] nextBinary() throws Exception {
            byte[] data = binaryQueue.poll(5, TimeUnit.SECONDS);
            assertThat(data).as("Expected binary WebSocket frame").isNotNull();
            return data;
        }

        void close() {
            if (webSocket != null) {
                try {
                    webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
            }
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            textBuffer.append(data);
            if (last) {
                textQueue.offer(textBuffer.toString());
                textBuffer.setLength(0);
            }
            ws.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            binaryQueue.offer(bytes);
            ws.request(1);
            return CompletableFuture.completedFuture(null);
        }
    }
}

