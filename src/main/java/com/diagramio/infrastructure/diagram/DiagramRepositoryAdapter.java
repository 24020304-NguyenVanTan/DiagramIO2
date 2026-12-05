package com.diagramio.infrastructure.diagram;

import com.diagramio.domain.diagram.Diagram;
import com.diagramio.domain.diagram.DiagramData;
import com.diagramio.domain.diagram.DiagramRepository;
import com.diagramio.domain.diagram.DiagramType;
import com.diagramio.domain.exception.OptimisticLockConflictException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
public class DiagramRepositoryAdapter implements DiagramRepository {

    private final DiagramJpaRepository repository;
    private final DiagramMapper mapper;
    private final Cache diagramCache;

    public DiagramRepositoryAdapter(DiagramJpaRepository repository, DiagramMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
        this.diagramCache = null;
    }

    @Autowired
    public DiagramRepositoryAdapter(DiagramJpaRepository repository, DiagramMapper mapper,
                                    ObjectProvider<CacheManager> cacheManagerProvider) {
        this.repository = repository;
        this.mapper = mapper;
        CacheManager manager = cacheManagerProvider.getIfAvailable();
        this.diagramCache = manager != null ? manager.getCache("diagramById") : null;
    }

    /**
     * Ghi ngay (saveAndFlush) để @Version kiểm tra và tăng version trong cùng lời gọi:
     * nếu người khác vừa ghi trước thì trả về 409 thay vì lỗi lúc commit.
     */
    @Override
    @CacheEvict(cacheNames = "diagramById", key = "#diagram.id", condition = "#diagram.id != null", beforeInvocation = true)
    public Diagram save(Diagram diagram) {
        try {
            return mapper.toDomain(repository.saveAndFlush(mapper.toEntity(diagram)));
        } catch (OptimisticLockingFailureException ex) {
            Integer currentVersion = repository.findById(diagram.getId()).map(DiagramEntity::getVersion).orElse(null);
            throw new OptimisticLockConflictException(diagram.getId(), diagram.getVersion(), currentVersion);
        }
    }

    @Override
    public Optional<Diagram> findById(UUID id) {
        boolean useCache = diagramCache != null && !TransactionSynchronizationManager.isActualTransactionActive();
        if (useCache) {
            Diagram cached = diagramCache.get(id, Diagram.class);
            if (cached != null) {
                return Optional.of(cached.copy());
            }
        }
        Optional<Diagram> loaded = repository.findById(id).map(mapper::toDomain);
        if (useCache && loaded.isPresent()) {
            diagramCache.put(id, loaded.get().copy());
        }
        return loaded;
    }

    @Override
    public List<Diagram> findByOwnerId(UUID ownerId, DiagramType diagramType, String title, int page, int size) {
        return findPage(ownerId, diagramType, title, PageRequest.of(page, size))
                .map(DiagramRepositoryAdapter::toSummaryDomain)
                .getContent();
    }

    @Override
    public long countByOwnerId(UUID ownerId, DiagramType diagramType, String title) {
        return findPage(ownerId, diagramType, title, PageRequest.of(0, 1)).getTotalElements();
    }

    @Override
    public List<Diagram> findPublicDiagrams(int page, int size) {
        return repository.findByIsPublicTrue(PageRequest.of(page, size))
                .map(DiagramRepositoryAdapter::toSummaryDomain)
                .getContent();
    }

    @Override
    public long countPublicDiagrams() {
        return repository.findByIsPublicTrue(PageRequest.of(0, 1)).getTotalElements();
    }

    @Override
    @Caching(evict = {
            @CacheEvict(cacheNames = "diagramById", key = "#id"),
            @CacheEvict(cacheNames = "shareByToken", allEntries = true)
    })
    public void deleteById(UUID id) {
        repository.deleteById(id);
    }

    private Page<DiagramSummaryView> findPage(
            UUID ownerId, DiagramType diagramType, String title, PageRequest pageRequest) {
        boolean hasDiagramType = diagramType != null;
        boolean hasTitle = title != null && !title.isBlank();

        if (hasDiagramType && hasTitle) {
            return repository.findByOwnerIdAndDiagramTypeAndTitleContainingIgnoreCase(
                    ownerId, diagramType.name(), title, pageRequest);
        }
        if (hasDiagramType) {
            return repository.findByOwnerIdAndDiagramType(ownerId, diagramType.name(), pageRequest);
        }
        if (hasTitle) {
            return repository.findByOwnerIdAndTitleContainingIgnoreCase(ownerId, title, pageRequest);
        }
        return repository.findByOwnerId(ownerId, pageRequest);
    }

    private static Diagram toSummaryDomain(DiagramSummaryView view) {
        return new Diagram(
                view.getId(),
                view.getTitle(),
                DiagramType.from(view.getDiagramType()),
                DiagramData.EMPTY,
                view.getVersion(),
                view.isPublic(),
                view.getOwnerId(),
                view.getUpdatedBy(),
                view.getCreatedAt(),
                view.getUpdatedAt()
        );
    }
}
