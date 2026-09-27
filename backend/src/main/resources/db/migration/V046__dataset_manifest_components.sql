ALTER TABLE dataset_versions
    ADD COLUMN IF NOT EXISTS schema_version VARCHAR(32),
    ADD COLUMN IF NOT EXISTS manifest_json JSONB,
    ADD COLUMN IF NOT EXISTS component_coverage_json JSONB,
    ADD COLUMN IF NOT EXISTS latest_complete_trading_date DATE,
    ADD COLUMN IF NOT EXISTS common_backtest_end DATE,
    ADD COLUMN IF NOT EXISTS point_in_time_json JSONB;

UPDATE dataset_versions
SET schema_version = COALESCE(schema_version, 'v1'),
    latest_complete_trading_date = COALESCE(latest_complete_trading_date, coverage_end),
    common_backtest_end = COALESCE(common_backtest_end, coverage_end)
WHERE schema_version IS NULL
   OR latest_complete_trading_date IS NULL
   OR common_backtest_end IS NULL;

ALTER TABLE dataset_versions
    ALTER COLUMN schema_version SET DEFAULT 'v1';

CREATE INDEX IF NOT EXISTS ix_dataset_versions_common_backtest_end
    ON dataset_versions(common_backtest_end, lifecycle_status, quality_status);
