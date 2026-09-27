CREATE TABLE IF NOT EXISTS backup_policies (
    id VARCHAR(40) PRIMARY KEY,
    rpo_minutes INTEGER NOT NULL CHECK (rpo_minutes > 0),
    rto_minutes INTEGER NOT NULL CHECK (rto_minutes > 0),
    retention_days INTEGER NOT NULL CHECK (retention_days > 0),
    owner_team VARCHAR(120) NOT NULL,
    owner_contact VARCHAR(240),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO backup_policies (id, rpo_minutes, rto_minutes, retention_days, owner_team, owner_contact)
VALUES ('default', 60, 240, 30, 'platform-ops', 'platform-ops@helix.local')
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS backup_snapshots (
    id VARCHAR(120) PRIMARY KEY,
    completed_at TIMESTAMPTZ,
    status VARCHAR(24) NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED')),
    size_bytes BIGINT NOT NULL DEFAULT 0 CHECK (size_bytes >= 0),
    checksum_status VARCHAR(24) NOT NULL CHECK (checksum_status IN ('PENDING', 'VERIFIED', 'FAILED')),
    storage VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_backup_snapshots_completed ON backup_snapshots(completed_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS backup_storage_checks (
    id VARCHAR(120) PRIMARY KEY,
    checked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status VARCHAR(24) NOT NULL CHECK (status IN ('HEALTHY', 'DEGRADED', 'FAILED', 'UNKNOWN')),
    used_bytes BIGINT NOT NULL DEFAULT 0 CHECK (used_bytes >= 0),
    available_bytes BIGINT NOT NULL DEFAULT 0 CHECK (available_bytes >= 0),
    message VARCHAR(500)
);

CREATE INDEX IF NOT EXISTS ix_backup_storage_checks_checked ON backup_storage_checks(checked_at DESC);

CREATE TABLE IF NOT EXISTS backup_recovery_drills (
    id VARCHAR(120) PRIMARY KEY,
    completed_at TIMESTAMPTZ,
    status VARCHAR(24) NOT NULL CHECK (status IN ('RUNNING', 'PASSED', 'FAILED')),
    rto_minutes INTEGER CHECK (rto_minutes IS NULL OR rto_minutes >= 0),
    message VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_backup_recovery_drills_completed ON backup_recovery_drills(completed_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS backup_operational_alerts (
    code VARCHAR(120) PRIMARY KEY,
    severity VARCHAR(24) NOT NULL CHECK (severity IN ('critical', 'warning', 'info')),
    title VARCHAR(200) NOT NULL,
    description VARCHAR(500) NOT NULL,
    source VARCHAR(120) NOT NULL,
    recommended_action VARCHAR(500) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_backup_operational_alerts_active ON backup_operational_alerts(active, created_at DESC);
