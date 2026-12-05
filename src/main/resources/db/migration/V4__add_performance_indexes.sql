-- Index cho các truy vấn chia sẻ, sơ đồ công khai và tìm kiếm theo tên
CREATE INDEX IF NOT EXISTS idx_diagram_shares_diagram ON diagram_shares(diagram_id);
CREATE INDEX IF NOT EXISTS idx_diagrams_public ON diagrams(is_public) WHERE is_public = TRUE;
CREATE INDEX IF NOT EXISTS idx_diagrams_owner_updated ON diagrams(owner_id, updated_at DESC);

CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX IF NOT EXISTS idx_diagrams_title_trgm ON diagrams USING gin (title gin_trgm_ops);
