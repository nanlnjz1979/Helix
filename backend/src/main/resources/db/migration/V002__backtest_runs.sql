CREATE TABLE IF NOT EXISTS backtest_runs (
    run_id VARCHAR(80) PRIMARY KEY,
    owner_id VARCHAR(80) NOT NULL,
    strategy_version_id VARCHAR(80) NOT NULL,
    status VARCHAR(32) NOT NULL,
    progress INTEGER NOT NULL DEFAULT 0 CHECK (progress BETWEEN 0 AND 100),
    current_stage VARCHAR(80),
    idempotency_key VARCHAR(200),
    request_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT backtest_runs_status_check CHECK (
        status IN ('created', 'submitting', 'queued', 'running', 'persisting',
                   'cancelling', 'succeeded', 'cancelled', 'failed', 'timed_out')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_backtest_runs_owner_idempotency
    ON backtest_runs (owner_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS ix_backtest_runs_owner_created
    ON backtest_runs (owner_id, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_backtest_runs_status_created
    ON backtest_runs (status, created_at);
