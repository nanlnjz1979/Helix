CREATE TABLE IF NOT EXISTS password_reset_requests (
    id VARCHAR(80) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    source_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (token_hash)
);

CREATE INDEX IF NOT EXISTS ix_password_reset_requests_user_source
    ON password_reset_requests(user_id, source_hash, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_password_reset_requests_token
    ON password_reset_requests(token_hash, expires_at);
