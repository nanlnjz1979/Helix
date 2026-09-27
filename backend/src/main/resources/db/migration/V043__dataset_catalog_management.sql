ALTER TABLE dataset_versions
    ADD COLUMN IF NOT EXISTS lifecycle_status VARCHAR(32);

ALTER TABLE dataset_versions
    ADD COLUMN IF NOT EXISTS source_provider VARCHAR(120),
    ADD COLUMN IF NOT EXISTS license_type VARCHAR(160),
    ADD COLUMN IF NOT EXISTS market VARCHAR(80),
    ADD COLUMN IF NOT EXISTS frequency VARCHAR(32),
    ADD COLUMN IF NOT EXISTS time_zone VARCHAR(64),
    ADD COLUMN IF NOT EXISTS service_status VARCHAR(32),
    ADD COLUMN IF NOT EXISTS generated_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS quality_report_ref VARCHAR(500),
    ADD COLUMN IF NOT EXISTS point_in_time_support BOOLEAN,
    ADD COLUMN IF NOT EXISTS registered_by VARCHAR(80),
    ADD COLUMN IF NOT EXISTS registered_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ;

UPDATE dataset_versions
SET lifecycle_status = COALESCE(lifecycle_status, 'ready'),
    service_status = COALESCE(service_status, 'available'),
    registered_at = COALESCE(registered_at, created_at),
    updated_at = COALESCE(updated_at, created_at)
WHERE lifecycle_status IS NULL
   OR service_status IS NULL
   OR registered_at IS NULL
   OR updated_at IS NULL;

ALTER TABLE dataset_versions
    ALTER COLUMN lifecycle_status SET DEFAULT 'registered',
    ALTER COLUMN lifecycle_status SET NOT NULL,
    ALTER COLUMN source_provider SET DEFAULT 'stockdata',
    ALTER COLUMN service_status SET DEFAULT 'unknown',
    ALTER COLUMN registered_at SET DEFAULT CURRENT_TIMESTAMP,
    ALTER COLUMN updated_at SET DEFAULT CURRENT_TIMESTAMP;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'dataset_versions_lifecycle_status_check'
    ) THEN
        ALTER TABLE dataset_versions ADD CONSTRAINT dataset_versions_lifecycle_status_check
            CHECK (lifecycle_status IN ('registered', 'ready', 'blocked', 'withdrawn'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_dataset_versions_lifecycle
    ON dataset_versions(lifecycle_status, quality_status, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_dataset_versions_source_market
    ON dataset_versions(source_provider, market, frequency);

INSERT INTO permissions (code, name) VALUES
    ('ADMIN_DATA_READ', '读取数据集目录与质量'),
    ('ADMIN_DATA_MANAGE', '登记和管理数据集版本')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_DATA_READ'), ('ADMIN', 'ADMIN_DATA_MANAGE')
ON CONFLICT DO NOTHING;
