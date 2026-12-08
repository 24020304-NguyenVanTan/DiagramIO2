package com.diagramio.domain.auth;

import java.util.Optional;
import java.util.UUID;

/** Cổng truy cập dữ liệu refresh token; tầng infrastructure cài đặt bằng JPA. */
public interface RefreshTokenRepository {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    RefreshToken save(RefreshToken refreshToken);

    /** Thu hồi toàn bộ refresh token thuộc cùng một chuỗi phiên (khi phát hiện token bị dùng lại). */
    void revokeByFamilyId(UUID familyId);
}
