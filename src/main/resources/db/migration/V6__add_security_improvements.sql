-- 1. Nhóm refresh token theo family_id để phát hiện tái sử dụng và thu hồi cả chuỗi token
ALTER TABLE refresh_tokens ADD COLUMN family_id UUID;
UPDATE refresh_tokens SET family_id = gen_random_uuid() WHERE family_id IS NULL;
ALTER TABLE refresh_tokens ALTER COLUMN family_id SET NOT NULL;
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens(family_id);

-- 2. Thời hạn tùy chọn cho liên kết chia sẻ (NULL = không hết hạn)
ALTER TABLE diagram_shares ADD COLUMN expires_at TIMESTAMP WITH TIME ZONE;

