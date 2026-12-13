package com.diagramio.domain.collaboration;

import java.util.Arrays;
import java.util.UUID;

/**
 * Thông điệp đồng bộ giữa các bản app (ví dụ qua Redis Pub/Sub).
 * {@code originInstanceId} giúp bản app phát tin bỏ qua chính thông điệp do mình gửi khi nhận lại từ kênh chung.
 */
public record CollaborationMessage(
        String originInstanceId,
        UUID diagramId,
        String senderClientId,
        Type type,
        byte[] binaryPayload,
        CollaboratorIdentity participant
) {
    public enum Type {
        CRDT_UPDATE,
        AWARENESS,
        PARTICIPANT_JOINED,
        PARTICIPANT_LEFT
    }

    public CollaborationMessage {
        if (binaryPayload != null) {
            binaryPayload = Arrays.copyOf(binaryPayload, binaryPayload.length);
        }
    }

    @Override
    public byte[] binaryPayload() {
        return binaryPayload == null ? null : Arrays.copyOf(binaryPayload, binaryPayload.length);
    }

    public static CollaborationMessage crdtUpdate(
            String originInstanceId, UUID diagramId, String senderClientId, byte[] payload) {
        return new CollaborationMessage(originInstanceId, diagramId, senderClientId, Type.CRDT_UPDATE, payload, null);
    }

    public static CollaborationMessage awareness(
            String originInstanceId, UUID diagramId, String senderClientId, byte[] payload) {
        return new CollaborationMessage(originInstanceId, diagramId, senderClientId, Type.AWARENESS, payload, null);
    }

    public static CollaborationMessage participantJoined(
            String originInstanceId, UUID diagramId, CollaboratorIdentity participant) {
        return new CollaborationMessage(
                originInstanceId, diagramId, participant.clientId(), Type.PARTICIPANT_JOINED, null, participant);
    }

    public static CollaborationMessage participantLeft(
            String originInstanceId, UUID diagramId, CollaboratorIdentity participant) {
        return new CollaborationMessage(
                originInstanceId, diagramId, participant.clientId(), Type.PARTICIPANT_LEFT, null, participant);
    }
}

