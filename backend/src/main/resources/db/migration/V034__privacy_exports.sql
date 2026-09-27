CREATE TABLE IF NOT EXISTS privacy_exports (
    id VARCHAR(80) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    scope VARCHAR(120) NOT NULL,
    payload_json TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    downloaded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_privacy_exports_owner_expiry
    ON privacy_exports(user_id, expires_at DESC, created_at DESC);
