package com.diagramio.api.diagram.dto;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Yêu cầu cập nhật một phần sơ đồ bằng RFC 6902 JSON Patch.
 * Chỉ cần gửi mảng {@code patch} thay vì toàn bộ {@code data} (tới 2 MB).
 */
public record PatchDiagramRequest(
        @NotNull Integer version,
        @NotNull
        @Schema(types = "array", implementation = Object.class,
                example = "[{\"op\": \"add\", \"path\": \"/nodes/-\", \"value\": {\"id\": \"n1\"}}]")
        JsonNode patch,
        @Size(min = 1, max = 255) String title,
        @Pattern(regexp = "UML|ERD") String diagramType,
        Boolean isPublic) {
}

