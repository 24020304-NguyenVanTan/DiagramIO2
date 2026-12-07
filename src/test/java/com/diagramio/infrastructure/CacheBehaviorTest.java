package com.diagramio.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.diagramio.config.CacheConfig;
import com.diagramio.domain.access.ShareRole;
import com.diagramio.domain.diagram.Diagram;
import com.diagramio.domain.diagram.DiagramData;
import com.diagramio.domain.diagram.DiagramRepository;
import com.diagramio.domain.diagram.DiagramType;
import com.diagramio.domain.share.DiagramShare;
import com.diagramio.domain.share.DiagramShareRepository;
import com.diagramio.infrastructure.diagram.DiagramEntity;
import com.diagramio.infrastructure.diagram.DiagramJpaRepository;
import com.diagramio.infrastructure.diagram.DiagramMapper;
import com.diagramio.infrastructure.diagram.DiagramRepositoryAdapter;
import com.diagramio.infrastructure.share.DiagramShareEntity;
import com.diagramio.infrastructure.share.DiagramShareJpaRepository;
import com.diagramio.infrastructure.share.DiagramShareMapper;
import com.diagramio.infrastructure.share.DiagramShareRepositoryAdapter;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(classes = {CacheBehaviorTest.TestBeans.class})
class CacheBehaviorTest {

    @Configuration
    @EnableCaching
    static class TestBeans {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(CacheConfig.SHARE_BY_TOKEN, CacheConfig.DIAGRAM_BY_ID);
        }
        @Bean
        DiagramJpaRepository diagramJpaRepository() {
            return mock(DiagramJpaRepository.class);
        }

        @Bean
        DiagramMapper diagramMapper() {
            return new DiagramMapper();
        }

        @Bean
        DiagramRepositoryAdapter diagramRepositoryAdapter(DiagramJpaRepository repo, DiagramMapper mapper,
                                                          ObjectProvider<CacheManager> cacheManagerProvider) {
            return new DiagramRepositoryAdapter(repo, mapper, cacheManagerProvider);
        }

        @Bean
        DiagramShareJpaRepository shareJpaRepository() {
            return mock(DiagramShareJpaRepository.class);
        }

        @Bean
        DiagramShareMapper shareMapper() {
            return new DiagramShareMapper();
        }

        @Bean
        DiagramShareRepositoryAdapter shareRepositoryAdapter(DiagramShareJpaRepository repo, DiagramShareMapper mapper) {
            return new DiagramShareRepositoryAdapter(repo, mapper);
        }
    }

    @Autowired
    private DiagramRepository diagramAdapter;

    @Autowired
    private DiagramJpaRepository diagramJpaRepository;

    @Autowired
    private DiagramShareRepository shareAdapter;

    @Autowired
    private DiagramShareJpaRepository shareJpaRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearCaches() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void shareTokenIsCachedAndEvictedOnRevokeAndRoleChange() {
        UUID shareId = UUID.randomUUID();
        UUID diagramId = UUID.randomUUID();
        String token = "abc123token";
        DiagramShareEntity entity = new DiagramShareEntity(shareId, diagramId, token, "view", Instant.now());
        when(shareJpaRepository.findByShareToken(token)).thenReturn(Optional.of(entity));
        when(shareJpaRepository.updateRole(shareId, diagramId, "edit")).thenReturn(1);

        Optional<DiagramShare> first = shareAdapter.findByShareToken(token);
        Optional<DiagramShare> second = shareAdapter.findByShareToken(token);
        assertThat(first).isPresent();
        assertThat(second).isPresent();
        verify(shareJpaRepository, times(1)).findByShareToken(token);

        shareAdapter.updateRole(shareId, diagramId, ShareRole.EDIT);
        shareAdapter.findByShareToken(token);
        verify(shareJpaRepository, times(2)).findByShareToken(token);

        shareAdapter.deleteById(shareId);
        shareAdapter.findByShareToken(token);
        verify(shareJpaRepository, times(3)).findByShareToken(token);
    }

    @Test
    void diagramIsCachedAndEvictedOnSaveAndDelete() {
        UUID diagramId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Instant now = Instant.now();
        Diagram domain = new Diagram(diagramId, "Test", DiagramType.ERD, DiagramData.EMPTY, 1,
                false, ownerId, ownerId, now, now);
        DiagramEntity entity = new DiagramMapper().toEntity(domain);
        when(diagramJpaRepository.findById(diagramId)).thenReturn(Optional.of(entity));
        when(diagramJpaRepository.saveAndFlush(any(DiagramEntity.class))).thenReturn(entity);

        assertThat(diagramAdapter.findById(diagramId)).isPresent();
        assertThat(diagramAdapter.findById(diagramId)).isPresent();
        verify(diagramJpaRepository, times(1)).findById(diagramId);

        diagramAdapter.save(domain);
        diagramAdapter.findById(diagramId);
        verify(diagramJpaRepository, times(2)).findById(diagramId);

        diagramAdapter.deleteById(diagramId);
        diagramAdapter.findById(diagramId);
        verify(diagramJpaRepository, times(3)).findById(diagramId);
    }
}
