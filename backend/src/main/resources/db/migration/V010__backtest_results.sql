CREATE TABLE IF NOT EXISTS backtest_results (
    result_id VARCHAR(120) PRIMARY KEY,
    run_id VARCHAR(80) NOT NULL UNIQUE REFERENCES backtest_runs(run_id),
    schema_version VARCHAR(20) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('succeeded', 'failed')),
    generated_at TIMESTAMPTZ NOT NULL,
    summary_json JSONB NOT NULL,
    series_json JSONB NOT NULL,
    warnings_json JSONB NOT NULL,
    runtime_json JSONB NOT NULL,
    payload_sha256 VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
