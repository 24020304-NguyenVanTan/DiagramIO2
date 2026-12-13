package com.diagramio.domain.collaboration;

import java.util.UUID;

/**
 * Danh tính của một người đang tham gia phiên cộng tác WebSocket.
 * Người đăng nhập dùng username thật; khách mở link chia sẻ hoặc sơ đồ công khai được cấp danh tính khách.
 */
public record CollaboratorIdentity(
        String clientId,
        UUID userId,
        String displayName,
        boolean guest,
        CollaboratorRole role
) {
}

