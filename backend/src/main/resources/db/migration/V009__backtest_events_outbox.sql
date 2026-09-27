CREATE TABLE IF NOT EXISTS backtest_events (
    event_id VARCHAR(120) PRIMARY KEY,
    run_id VARCHAR(80) NOT NULL REFERENCES backtest_runs(run_id),
    sequence_no BIGINT NOT NULL CHECK (sequence_no >= 0),
    occurred_at TIMESTAMPTZ NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload_json JSONB NOT NULL,
    payload_sha256 VARCHAR(200) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (run_id, sequence_no)
);

CREATE INDEX IF NOT EXISTS ix_backtest_events_run_sequence
    ON backtest_events (run_id, sequence_no);

CREATE TABLE IF NOT EXISTS outbox_events (
    event_id VARCHAR(120) PRIMARY KEY,
    aggregate_type VARCHAR(80) NOT NULL,
    aggregate_id VARCHAR(80) NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    payload_json JSONB NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'published', 'failed')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_outbox_pending_available
    ON outbox_events (status, available_at, created_at)
    WHERE status = 'pending';
