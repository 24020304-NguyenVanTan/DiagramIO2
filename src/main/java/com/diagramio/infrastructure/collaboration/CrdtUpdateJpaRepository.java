package com.diagramio.infrastructure.collaboration;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CrdtUpdateJpaRepository extends JpaRepository<CrdtUpdateEntity, Long> {

    List<CrdtUpdateEntity> findByDiagramIdOrderByIdAsc(UUID diagramId);

    void deleteByDiagramId(UUID diagramId);
}

