CREATE TABLE IF NOT EXISTS backtest_reports (
    report_id VARCHAR(120) PRIMARY KEY,
    run_id VARCHAR(80) NOT NULL UNIQUE REFERENCES backtest_runs(run_id),
    owner_id VARCHAR(120) NOT NULL,
    format VARCHAR(16) NOT NULL CHECK (format IN ('html')),
    status VARCHAR(16) NOT NULL CHECK (status IN ('READY', 'FAILED')),
    content TEXT,
    sha256 VARCHAR(200),
    error_message TEXT,
    generated_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_backtest_reports_owner ON backtest_reports(owner_id, generated_at DESC);
