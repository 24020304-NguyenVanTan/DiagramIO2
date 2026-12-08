package com.diagramio.domain.collaboration;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

/** Một gói tin cập nhật CRDT nhị phân (Yjs/Automerge) được lưu lại để đồng bộ cho người vào sau. */
public record CrdtUpdate(
        Long id,
        UUID diagramId,
        byte[] payload,
        UUID createdBy,
        Instant createdAt
) {
    /** Giới hạn kích thước mỗi gói tin CRDT (2 MB), khớp với giới hạn dữ liệu sơ đồ. */
    public static final int MAX_PAYLOAD_BYTES = 2 * 1024 * 1024;

    public CrdtUpdate {
        if (diagramId == null) {
            throw new IllegalArgumentException("diagramId must not be null");
        }
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("CRDT update payload must not be empty");
        }
        if (payload.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("CRDT update payload exceeds maximum size of 2 MB");
        }
        payload = Arrays.copyOf(payload, payload.length);
    }

    @Override
    public byte[] payload() {
        return Arrays.copyOf(payload, payload.length);
    }
}

