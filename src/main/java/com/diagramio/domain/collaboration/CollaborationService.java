package com.diagramio.domain.collaboration;

import com.diagramio.domain.access.Caller;
import com.diagramio.domain.access.DiagramAccess;
import com.diagramio.domain.access.Permission;
import com.diagramio.domain.diagram.Diagram;
import com.diagramio.domain.user.User;
import com.diagramio.domain.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Nghiệp vụ cộng tác thời gian thực: kiểm tra quyền qua {@link DiagramAccess}, cấp danh tính
 * người dùng / khách và lưu-đọc các gói tin CRDT nhị phân.
 */
public class CollaborationService {

    private final DiagramAccess diagramAccess;
    private final UserRepository userRepository;
    private final CrdtUpdateRepository crdtUpdateRepository;

    public CollaborationService(
            DiagramAccess diagramAccess,
            UserRepository userRepository,
            CrdtUpdateRepository crdtUpdateRepository) {
        this.diagramAccess = diagramAccess;
        this.userRepository = userRepository;
        this.crdtUpdateRepository = crdtUpdateRepository;
    }

    /**
     * Kiểm tra quyền xem sơ đồ khi mở kết nối WebSocket và cấp danh tính cho phiên cộng tác.
     * Trả về 404/401/403 thông qua {@link DiagramAccess} nếu không hợp lệ.
     */
    public CollaboratorIdentity join(UUID diagramId, Caller caller, String clientId) {
        Diagram diagram = diagramAccess.require(diagramId, caller, Permission.VIEW);
        CollaboratorRole role = resolveRole(diagram, caller);
        if (caller.userId() != null) {
            String displayName = userRepository.findById(caller.userId())
                    .map(User::username)
                    .orElseGet(() -> guestName(clientId));
            return new CollaboratorIdentity(clientId, caller.userId(), displayName, false, role);
        }
        return new CollaboratorIdentity(clientId, null, guestName(clientId), true, role);
    }

    /** Tải toàn bộ lịch sử gói tin CRDT nhị phân theo thứ tự để client mới vào tự gộp trạng thái. */
    public List<CrdtUpdate> loadHistory(UUID diagramId, Caller caller) {
        diagramAccess.require(diagramId, caller, Permission.VIEW);
        return crdtUpdateRepository.findByDiagramIdOrderByIdAsc(diagramId);
    }

    /**
     * Kiểm tra quyền sửa sơ đồ và lưu gói tin CRDT nhị phân mới.
     * Người chỉ có quyền xem (hoặc link đã bị thu hồi) sẽ bị từ chối với 401/403.
     */
    public CrdtUpdate recordUpdate(UUID diagramId, Caller caller, byte[] payload) {
        diagramAccess.require(diagramId, caller, Permission.EDIT);
        CrdtUpdate update = new CrdtUpdate(null, diagramId, payload, caller.userId(), Instant.now());
        return crdtUpdateRepository.save(update);
    }

    private static CollaboratorRole resolveRole(Diagram diagram, Caller caller) {
        if (caller.canManage(diagram)) {
            return CollaboratorRole.OWNER;
        }
        if (caller.canEdit(diagram)) {
            return CollaboratorRole.EDITOR;
        }
        return CollaboratorRole.VIEWER;
    }

    private static String guestName(String clientId) {
        String suffix = (clientId != null && clientId.length() >= 4)
                ? clientId.substring(0, 4)
                : UUID.randomUUID().toString().substring(0, 4);
        return "Guest-" + suffix;
    }
}

