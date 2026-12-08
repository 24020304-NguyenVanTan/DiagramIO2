package com.diagramio.infrastructure.collaboration;

import com.diagramio.domain.collaboration.CrdtUpdate;
import com.diagramio.domain.collaboration.CrdtUpdateRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class CrdtUpdateRepositoryAdapter implements CrdtUpdateRepository {

    private final CrdtUpdateJpaRepository jpaRepository;

    public CrdtUpdateRepositoryAdapter(CrdtUpdateJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public CrdtUpdate save(CrdtUpdate update) {
        CrdtUpdateEntity entity = new CrdtUpdateEntity(
                update.id(),
                update.diagramId(),
                update.payload(),
                update.createdBy(),
                update.createdAt());
        CrdtUpdateEntity saved = jpaRepository.save(entity);
        return toDomain(saved);
    }

    @Override
    public List<CrdtUpdate> findByDiagramIdOrderByIdAsc(UUID diagramId) {
        return jpaRepository.findByDiagramIdOrderByIdAsc(diagramId).stream()
                .map(CrdtUpdateRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    public void deleteByDiagramId(UUID diagramId) {
        jpaRepository.deleteByDiagramId(diagramId);
    }

    private static CrdtUpdate toDomain(CrdtUpdateEntity entity) {
        return new CrdtUpdate(
                entity.getId(),
                entity.getDiagramId(),
                entity.getPayload(),
                entity.getCreatedBy(),
                entity.getCreatedAt());
    }
}

