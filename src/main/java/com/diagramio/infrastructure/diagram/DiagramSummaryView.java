package com.diagramio.infrastructure.diagram;

import java.time.Instant;
import java.util.UUID;

/** Projection bỏ qua cột {@code data} (tới 2 MB) khi lấy danh sách sơ đồ. */
public interface DiagramSummaryView {

    UUID getId();

    String getTitle();

    String getDiagramType();

    Integer getVersion();

    boolean getIsPublic();

    UUID getOwnerId();

    UUID getUpdatedBy();

    Instant getCreatedAt();

    Instant getUpdatedAt();
}
