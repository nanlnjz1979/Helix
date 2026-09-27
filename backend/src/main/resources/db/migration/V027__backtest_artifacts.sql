CREATE TABLE IF NOT EXISTS backtest_artifacts (
    artifact_id VARCHAR(120) PRIMARY KEY,
    run_id VARCHAR(80) NOT NULL REFERENCES backtest_runs(run_id),
    owner_id VARCHAR(120) NOT NULL,
    name VARCHAR(128) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('available', 'generating', 'failed', 'expired', 'revoked')),
    object_key VARCHAR(512),
    format VARCHAR(64),
    content_type VARCHAR(160),
    size_bytes BIGINT CHECK (size_bytes IS NULL OR size_bytes >= 0),
    sha256 VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT uq_backtest_artifacts_run_name UNIQUE (run_id, name),
    CONSTRAINT ck_backtest_artifacts_sha256 CHECK (sha256 IS NULL OR sha256 ~ '^sha256:[0-9a-f]{64}$')
);

CREATE INDEX IF NOT EXISTS idx_backtest_artifacts_owner_run
    ON backtest_artifacts(owner_id, run_id, name);
