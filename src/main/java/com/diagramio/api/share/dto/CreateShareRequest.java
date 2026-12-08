package com.diagramio.api.share.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** role được kiểm tra một lần ở ShareRole.from (sai thì 400); expiresAt tùy chọn (nếu có phải ở tương lai). */
public record CreateShareRequest(
        @Schema(description = "Quyền hạn chia sẻ: view (chỉ xem) hoặc edit (chỉnh sửa)", example = "view",
                allowableValues = {"view", "edit"}, requiredMode = Schema.RequiredMode.REQUIRED)
        String role,

        @Schema(description = "Thời điểm hết hạn liên kết (ISO-8601 UTC). Bỏ trống nếu không giới hạn.",
                example = "2026-12-31T23:59:59Z", nullable = true)
        Instant expiresAt
) {
    public CreateShareRequest(String role) {
        this(role, null);
    }
}
