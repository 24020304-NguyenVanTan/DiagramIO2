package com.diagramio.config;

import com.diagramio.api.collaboration.DiagramCollaborationWebSocketHandler;
import com.diagramio.domain.access.DiagramAccess;
import com.diagramio.domain.collaboration.CollaborationBroker;
import com.diagramio.domain.collaboration.CollaborationService;
import com.diagramio.domain.collaboration.CrdtUpdateRepository;
import com.diagramio.domain.diagram.DiagramRepository;
import com.diagramio.domain.share.ShareService;
import com.diagramio.domain.user.UserRepository;
import com.diagramio.infrastructure.collaboration.InMemoryCollaborationBroker;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Lắp ghép các bean cộng tác thời gian thực (dùng InMemoryCollaborationBroker, không cần Redis).
 */
@Configuration
public class CollaborationConfig {

    @Bean
    public CollaborationService collaborationService(
            DiagramRepository diagramRepository,
            UserRepository userRepository,
            CrdtUpdateRepository crdtUpdateRepository) {
        return new CollaborationService(
                new DiagramAccess(diagramRepository), userRepository, crdtUpdateRepository);
    }

    @Bean
    public CollaborationBroker collaborationBroker() {
        return new InMemoryCollaborationBroker();
    }

    @Bean
    public DiagramCollaborationWebSocketHandler diagramCollaborationWebSocketHandler(
            CollaborationService collaborationService,
            ShareService shareService,
            CollaborationBroker collaborationBroker,
            ObjectMapper objectMapper) {
        return new DiagramCollaborationWebSocketHandler(
                collaborationService, shareService, collaborationBroker, objectMapper);
    }
}
