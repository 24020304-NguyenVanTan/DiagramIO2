package com.diagramio.domain.collaboration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.diagramio.domain.access.Caller;
import com.diagramio.domain.access.DiagramAccess;
import com.diagramio.domain.access.ShareRole;
import com.diagramio.domain.diagram.Diagram;
import com.diagramio.domain.diagram.DiagramData;
import com.diagramio.domain.diagram.DiagramRepository;
import com.diagramio.domain.diagram.DiagramType;
import com.diagramio.domain.exception.DiagramNotFoundException;
import com.diagramio.domain.exception.ForbiddenException;
import com.diagramio.domain.exception.UnauthorizedException;
import com.diagramio.domain.user.User;
import com.diagramio.domain.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CollaborationServiceTest {

    private DiagramRepository diagramRepository;
    private UserRepository userRepository;
    private CrdtUpdateRepository crdtUpdateRepository;
    private CollaborationService service;

    private UUID ownerId;
    private UUID otherUserId;
    private UUID diagramId;
    private Diagram privateDiagram;
    private Diagram publicDiagram;

    @BeforeEach
    void setUp() {
        diagramRepository = mock(DiagramRepository.class);
        userRepository = mock(UserRepository.class);
        crdtUpdateRepository = mock(CrdtUpdateRepository.class);
        service = new CollaborationService(new DiagramAccess(diagramRepository), userRepository, crdtUpdateRepository);

        ownerId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();
        diagramId = UUID.randomUUID();
        privateDiagram = new Diagram(diagramId, "Auth ERD", DiagramType.ERD, DiagramData.EMPTY, 1,
                false, ownerId, ownerId, Instant.now(), Instant.now());
        publicDiagram = new Diagram(diagramId, "Public UML", DiagramType.UML, DiagramData.EMPTY, 1,
                true, ownerId, ownerId, Instant.now(), Instant.now());
    }

    @Test
    void joinAsOwnerReturnsOwnerIdentityWithUsername() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));
        when(userRepository.findById(ownerId)).thenReturn(Optional.of(
                new User(ownerId, "alice", "alice@example.com", "hash", Instant.now())));

        CollaboratorIdentity identity = service.join(diagramId, Caller.user(ownerId), "client-1234");

        assertThat(identity.clientId()).isEqualTo("client-1234");
        assertThat(identity.userId()).isEqualTo(ownerId);
        assertThat(identity.displayName()).isEqualTo("alice");
        assertThat(identity.guest()).isFalse();
        assertThat(identity.role()).isEqualTo(CollaboratorRole.OWNER);
    }

    @Test
    void joinAsGuestWithEditShareTokenReturnsEditorGuestIdentity() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));

        CollaboratorIdentity identity = service.join(
                diagramId, Caller.shareToken(diagramId, ShareRole.EDIT), "abcd-5678");

        assertThat(identity.userId()).isNull();
        assertThat(identity.guest()).isTrue();
        assertThat(identity.displayName()).isEqualTo("Guest-abcd");
        assertThat(identity.role()).isEqualTo(CollaboratorRole.EDITOR);
    }

    @Test
    void joinAsAnonymousOnPublicDiagramReturnsViewerGuestIdentity() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(publicDiagram));

        CollaboratorIdentity identity = service.join(diagramId, Caller.anonymous(), "9999-xyz");

        assertThat(identity.guest()).isTrue();
        assertThat(identity.role()).isEqualTo(CollaboratorRole.VIEWER);
    }

    @Test
    void joinAsAnonymousOnPrivateDiagramThrowsUnauthorized() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));

        assertThatThrownBy(() -> service.join(diagramId, Caller.anonymous(), "c1"))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void joinAsOtherUserOnPrivateDiagramThrowsForbidden() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));

        assertThatThrownBy(() -> service.join(diagramId, Caller.user(otherUserId), "c1"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void joinMissingDiagramThrowsNotFound() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.join(diagramId, Caller.user(ownerId), "c1"))
                .isInstanceOf(DiagramNotFoundException.class);
    }

    @Test
    void recordUpdateSavesBinaryPayloadForEditor() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));
        when(crdtUpdateRepository.save(any())).thenAnswer(inv -> {
            CrdtUpdate u = inv.getArgument(0);
            return new CrdtUpdate(1L, u.diagramId(), u.payload(), u.createdBy(), u.createdAt());
        });

        byte[] payload = new byte[]{1, 2, 3, 4};
        CrdtUpdate saved = service.recordUpdate(diagramId, Caller.shareToken(diagramId, ShareRole.EDIT), payload);

        assertThat(saved.id()).isEqualTo(1L);
        assertThat(saved.payload()).containsExactly(1, 2, 3, 4);
        assertThat(saved.createdBy()).isNull();
        verify(crdtUpdateRepository).save(any());
    }

    @Test
    void recordUpdateRejectsViewShareTokenWithForbidden() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));

        assertThatThrownBy(() -> service.recordUpdate(
                diagramId, Caller.shareToken(diagramId, ShareRole.VIEW), new byte[]{1, 2}))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void recordUpdateRejectsEmptyOrOversizedPayload() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(privateDiagram));

        assertThatThrownBy(() -> service.recordUpdate(diagramId, Caller.user(ownerId), new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);

        byte[] tooBig = new byte[CrdtUpdate.MAX_PAYLOAD_BYTES + 1];
        assertThatThrownBy(() -> service.recordUpdate(diagramId, Caller.user(ownerId), tooBig))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void loadHistoryReturnsOrderedUpdates() {
        when(diagramRepository.findById(diagramId)).thenReturn(Optional.of(publicDiagram));
        CrdtUpdate u1 = new CrdtUpdate(1L, diagramId, new byte[]{10}, ownerId, Instant.now());
        CrdtUpdate u2 = new CrdtUpdate(2L, diagramId, new byte[]{20}, null, Instant.now());
        when(crdtUpdateRepository.findByDiagramIdOrderByIdAsc(diagramId)).thenReturn(List.of(u1, u2));

        List<CrdtUpdate> history = service.loadHistory(diagramId, Caller.anonymous());

        assertThat(history).hasSize(2);
        assertThat(history.get(0).payload()).containsExactly(10);
        assertThat(history.get(1).payload()).containsExactly(20);
    }
}

