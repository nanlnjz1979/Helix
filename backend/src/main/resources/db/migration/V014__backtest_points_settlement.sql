ALTER TABLE points_ledger_entries
    ADD COLUMN IF NOT EXISTS available_delta NUMERIC(20, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS held_delta NUMERIC(20, 4) NOT NULL DEFAULT 0;

UPDATE points_ledger_entries
SET available_delta = -amount,
    held_delta = amount
WHERE entry_type = 'HOLD'
  AND available_delta = 0
  AND held_delta = 0;

CREATE TABLE IF NOT EXISTS points_settlements (
    run_id VARCHAR(80) PRIMARY KEY REFERENCES backtest_runs(run_id),
    account_id VARCHAR(80) REFERENCES points_accounts(id),
    status VARCHAR(24) NOT NULL CHECK (status IN ('SETTLED', 'REFUNDED')),
    quoted_points NUMERIC(20, 4) NOT NULL,
    actual_points NUMERIC(20, 4) NOT NULL DEFAULT 0,
    released_points NUMERIC(20, 4) NOT NULL DEFAULT 0,
    refunded_points NUMERIC(20, 4) NOT NULL DEFAULT 0,
    reason VARCHAR(120) NOT NULL,
    idempotency_key VARCHAR(180) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_points_settlements_account_created
    ON points_settlements(account_id, created_at DESC);
