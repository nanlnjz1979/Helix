CREATE TABLE IF NOT EXISTS backtest_quota_daily_usage (
    owner_id VARCHAR(80) NOT NULL REFERENCES users(id),
    usage_date DATE NOT NULL,
    used_count INTEGER NOT NULL DEFAULT 0 CHECK (used_count >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_id, usage_date)
);

CREATE TABLE IF NOT EXISTS backtest_concurrency_leases (
    run_id VARCHAR(80) PRIMARY KEY REFERENCES backtest_runs(run_id),
    owner_id VARCHAR(80) NOT NULL REFERENCES users(id),
    usage_date DATE NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('HELD', 'RELEASED')),
    max_concurrent INTEGER CHECK (max_concurrent IS NULL OR max_concurrent > 0),
    max_daily INTEGER CHECK (max_daily IS NULL OR max_daily > 0),
    acquired_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    released_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS ix_backtest_concurrency_owner_status
    ON backtest_concurrency_leases(owner_id, status);

CREATE TABLE IF NOT EXISTS backtest_resource_usage (
    run_id VARCHAR(80) PRIMARY KEY REFERENCES backtest_runs(run_id),
    owner_id VARCHAR(80) NOT NULL REFERENCES users(id),
    cpu_seconds NUMERIC(20, 6),
    peak_memory_bytes BIGINT,
    duration_ms BIGINT,
    output_bytes BIGINT,
    sdk_version VARCHAR(120),
    worker_image_digest VARCHAR(220),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT backtest_resource_usage_nonnegative CHECK (
        (cpu_seconds IS NULL OR cpu_seconds >= 0)
        AND (peak_memory_bytes IS NULL OR peak_memory_bytes >= 0)
        AND (duration_ms IS NULL OR duration_ms >= 0)
        AND (output_bytes IS NULL OR output_bytes >= 0)
    )
);
