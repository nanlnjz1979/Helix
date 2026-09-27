ALTER TABLE backtest_runs
    ADD COLUMN IF NOT EXISTS parent_run_id VARCHAR(80) REFERENCES backtest_runs(run_id),
    ADD COLUMN IF NOT EXISTS retry_no INTEGER NOT NULL DEFAULT 0 CHECK (retry_no >= 0);

CREATE INDEX IF NOT EXISTS ix_backtest_runs_parent_retry
    ON backtest_runs (parent_run_id, retry_no);
