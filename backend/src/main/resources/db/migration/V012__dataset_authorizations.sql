CREATE TABLE IF NOT EXISTS dataset_authorizations (
    id VARCHAR(80) PRIMARY KEY,
    dataset_id VARCHAR(80) NOT NULL,
    dataset_version VARCHAR(80) NOT NULL,
    subject_type VARCHAR(32) NOT NULL
        CHECK (subject_type IN ('PUBLIC', 'USER', 'CATEGORY')),
    subject_id VARCHAR(120) NOT NULL,
    scope VARCHAR(80) NOT NULL DEFAULT 'BACKTEST',
    starts_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,
    reason VARCHAR(500) NOT NULL,
    created_by VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (dataset_id, dataset_version)
        REFERENCES dataset_versions(id, version),
    UNIQUE (dataset_id, dataset_version, subject_type, subject_id, scope, starts_at)
);

CREATE INDEX IF NOT EXISTS ix_dataset_authorizations_lookup
    ON dataset_authorizations(dataset_id, dataset_version, scope, subject_type, subject_id,
                               starts_at, expires_at);

-- Existing ready datasets remain usable after introducing the authorization gate.
INSERT INTO dataset_authorizations (
    id, dataset_id, dataset_version, subject_type, subject_id, scope,
    starts_at, reason, created_by
)
SELECT 'dsa_public_' || md5(dv.id || ':' || dv.version),
       dv.id, dv.version, 'PUBLIC', '*', 'BACKTEST',
       TIMESTAMPTZ '1970-01-01 00:00:00+00',
       'R4-05 migration: existing ready dataset is public', 'system'
FROM dataset_versions dv
WHERE dv.quality_status = 'ready'
ON CONFLICT DO NOTHING;
