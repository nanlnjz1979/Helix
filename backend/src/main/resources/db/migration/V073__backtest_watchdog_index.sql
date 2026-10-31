CREATE INDEX IF NOT EXISTS ix_backtest_events_run_occurred
    ON backtest_events(run_id, occurred_at DESC);
