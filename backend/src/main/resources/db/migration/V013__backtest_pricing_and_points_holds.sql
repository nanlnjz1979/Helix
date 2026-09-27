ALTER TABLE backtest_runs
    ADD COLUMN IF NOT EXISTS quoted_points NUMERIC(20, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS held_points NUMERIC(20, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS pricing_policy_version INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS quote_expires_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS ix_backtest_runs_quote_expiry
    ON backtest_runs (quote_expires_at)
    WHERE quote_expires_at IS NOT NULL;
