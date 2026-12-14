package com.diagramio.domain.auth;

import java.time.Instant;
import java.util.UUID;

/**
 * Refresh token đã lưu. Chỉ giữ bản băm SHA-256 (tokenHash), không giữ token gốc.
 * {@code familyId} gom các token trong cùng một phiên đăng nhập (sau mỗi lần rotation)
 * để thu hồi cả chuỗi khi phát hiện token cũ bị dùng lại.
 */
public record RefreshToken(UUID id, UUID userId, UUID familyId, String tokenHash, Instant expiresAt, boolean revoked) {

    public RefreshToken(UUID id, UUID userId, String tokenHash, Instant expiresAt, boolean revoked) {
        this(id, userId, id, tokenHash, expiresAt, revoked);
    }

    /** Còn dùng được: chưa bị thu hồi và chưa hết hạn. */
    public boolean isUsable(Instant now) {
        return !revoked && now.isBefore(expiresAt);
    }

    public RefreshToken revoke() {
        return new RefreshToken(id, userId, familyId, tokenHash, expiresAt, true);
    }
}
