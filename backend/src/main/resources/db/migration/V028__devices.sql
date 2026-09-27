CREATE TABLE IF NOT EXISTS devices (
    id VARCHAR(100) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL REFERENCES users(id),
    platform VARCHAR(20) NOT NULL CHECK (platform IN ('IOS', 'ANDROID', 'MINI_PROGRAM', 'WEB')),
    installation_id VARCHAR(200) NOT NULL,
    push_token_hash CHAR(64),
    app_version VARCHAR(80) NOT NULL,
    notification_permission VARCHAR(40),
    registered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT uq_devices_user_installation UNIQUE (user_id, installation_id)
);

CREATE INDEX IF NOT EXISTS ix_devices_user_active
    ON devices(user_id, revoked_at, updated_at DESC);
