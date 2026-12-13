package com.diagramio.api.collaboration;

import com.diagramio.domain.collaboration.CollaboratorIdentity;
import java.util.List;
import java.util.UUID;

/**
 * Định dạng giao thức WebSocket cho cộng tác thời gian thực:
 * <ul>
 *   <li>Khung nhị phân (Binary): byte đầu tiên là loại khung:
 *     <ul>
 *       <li>{@code 0x00} + bytes CRDT: gói tin cập nhật trạng thái CRDT (Yjs/Automerge), được lưu DB và broadcast.</li>
 *       <li>{@code 0x01} + bytes awareness: trạng thái con trỏ/vùng chọn tức thời, chỉ broadcast, không lưu DB.</li>
 *     </ul>
 *   </li>
 *   <li>Khung văn bản (Text JSON): các sự kiện phiên ({@code WELCOME}, {@code PARTICIPANT_JOINED},
 *       {@code PARTICIPANT_LEFT}, {@code ERROR}).</li>
 * </ul>
 */
public final class CollaborationWsProtocol {

    public static final byte FRAME_CRDT_UPDATE = 0x00;
    public static final byte FRAME_AWARENESS = 0x01;

    public static final String ATTR_DIAGRAM_ID = "collab.diagramId";
    public static final String ATTR_CALLER = "collab.caller";
    public static final String ATTR_IDENTITY = "collab.identity";
    public static final String ATTR_SHARE_TOKEN = "collab.shareToken";

    private CollaborationWsProtocol() {
    }

    public static byte[] encodeBinaryFrame(byte frameType, byte[] payload) {
        byte[] frame = new byte[1 + payload.length];
        frame[0] = frameType;
        System.arraycopy(payload, 0, frame, 1, payload.length);
        return frame;
    }

    public record WelcomeEvent(
            String type,
            UUID diagramId,
            CollaboratorIdentity self,
            List<CollaboratorIdentity> participants
    ) {
        public static WelcomeEvent of(UUID diagramId, CollaboratorIdentity self, List<CollaboratorIdentity> participants) {
            return new WelcomeEvent("WELCOME", diagramId, self, participants);
        }
    }

    public record ParticipantEvent(
            String type,
            UUID diagramId,
            CollaboratorIdentity participant
    ) {
        public static ParticipantEvent joined(UUID diagramId, CollaboratorIdentity participant) {
            return new ParticipantEvent("PARTICIPANT_JOINED", diagramId, participant);
        }

        public static ParticipantEvent left(UUID diagramId, CollaboratorIdentity participant) {
            return new ParticipantEvent("PARTICIPANT_LEFT", diagramId, participant);
        }
    }

    public record ErrorEvent(
            String type,
            int status,
            String message
    ) {
        public static ErrorEvent of(int status, String message) {
            return new ErrorEvent("ERROR", status, message);
        }
    }
}

