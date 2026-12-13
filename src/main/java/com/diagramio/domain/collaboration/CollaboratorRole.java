package com.diagramio.domain.collaboration;

/** Vai trò của một phiên cộng tác thời gian thực trên sơ đồ. */
public enum CollaboratorRole {
    OWNER,
    EDITOR,
    VIEWER;

    public boolean canEdit() {
        return this == OWNER || this == EDITOR;
    }
}

