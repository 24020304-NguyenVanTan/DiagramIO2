-- Lưu các gói tin cập nhật CRDT nhị phân (Yjs/Automerge) cho cộng tác thời gian thực
CREATE TABLE diagram_crdt_updates (
    id BIGSERIAL PRIMARY KEY,
    diagram_id UUID NOT NULL REFERENCES diagrams(id) ON DELETE CASCADE,
    payload BYTEA NOT NULL,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_diagram_crdt_updates_diagram_id ON diagram_crdt_updates(diagram_id, id);

