CREATE TABLE IF NOT EXISTS lifecycle_policies (
    id VARCHAR(40) PRIMARY KEY,
    result_retention_days INTEGER NOT NULL CHECK (result_retention_days > 0),
    log_retention_days INTEGER NOT NULL CHECK (log_retention_days > 0),
    report_retention_days INTEGER NOT NULL CHECK (report_retention_days > 0),
    temp_retention_hours INTEGER NOT NULL CHECK (temp_retention_hours > 0),
    owner_team VARCHAR(120) NOT NULL,
    owner_contact VARCHAR(240),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO lifecycle_policies (id, result_retention_days, log_retention_days, report_retention_days,
                                temp_retention_hours, owner_team, owner_contact)
VALUES ('default', 90, 14, 30, 48, 'platform-ops', 'platform-ops@helix.local')
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS lifecycle_cleanup_runs (
    id VARCHAR(120) PRIMARY KEY,
    started_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    status VARCHAR(24) NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED')),
    scanned_count BIGINT NOT NULL DEFAULT 0 CHECK (scanned_count >= 0),
    deleted_count BIGINT NOT NULL DEFAULT 0 CHECK (deleted_count >= 0),
    skipped_count BIGINT NOT NULL DEFAULT 0 CHECK (skipped_count >= 0),
    orphan_count BIGINT NOT NULL DEFAULT 0 CHECK (orphan_count >= 0),
    message VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_lifecycle_cleanup_runs_started ON lifecycle_cleanup_runs(started_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS lifecycle_artifact_projections (
    id VARCHAR(160) PRIMARY KEY,
    artifact_type VARCHAR(24) NOT NULL CHECK (artifact_type IN ('result', 'log', 'report', 'temp')),
    status VARCHAR(24) NOT NULL CHECK (status IN ('ACTIVE', 'ELIGIBLE', 'EXPIRED', 'ORPHANED')),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ,
    size_bytes BIGINT NOT NULL DEFAULT 0 CHECK (size_bytes >= 0),
    run_id VARCHAR(80),
    reason VARCHAR(500),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_lifecycle_artifacts_expiry
    ON lifecycle_artifact_projections(expires_at ASC NULLS LAST, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS ix_lifecycle_artifacts_status
    ON lifecycle_artifact_projections(status, artifact_type, created_at DESC);

CREATE TABLE IF NOT EXISTS lifecycle_operational_alerts (
    code VARCHAR(120) PRIMARY KEY,
    severity VARCHAR(24) NOT NULL CHECK (severity IN ('critical', 'warning', 'info')),
    title VARCHAR(200) NOT NULL,
    description VARCHAR(500) NOT NULL,
    source VARCHAR(120) NOT NULL,
    recommended_action VARCHAR(500) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_lifecycle_operational_alerts_active
    ON lifecycle_operational_alerts(active, created_at DESC);
