package com.diagramio.infrastructure.diagram;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DiagramJpaRepository extends JpaRepository<DiagramEntity, UUID> {

    Page<DiagramSummaryView> findByOwnerId(UUID ownerId, Pageable pageable);

    Page<DiagramSummaryView> findByOwnerIdAndDiagramType(
            UUID ownerId, String diagramType, Pageable pageable);

    Page<DiagramSummaryView> findByOwnerIdAndTitleContainingIgnoreCase(
            UUID ownerId, String title, Pageable pageable);

    Page<DiagramSummaryView> findByOwnerIdAndDiagramTypeAndTitleContainingIgnoreCase(
            UUID ownerId, String diagramType, String title,
            Pageable pageable);

    Page<DiagramSummaryView> findByIsPublicTrue(Pageable pageable);
}
