CREATE TABLE IF NOT EXISTS points_admin_adjustment_batches (
    id VARCHAR(100) PRIMARY KEY,
    actor_id VARCHAR(80) NOT NULL REFERENCES users(id),
    idempotency_key VARCHAR(160) NOT NULL UNIQUE,
    reason VARCHAR(500) NOT NULL,
    item_count INTEGER NOT NULL CHECK (item_count > 0 AND item_count <= 100),
    grant_total NUMERIC(20, 4) NOT NULL CHECK (grant_total >= 0),
    deduct_total NUMERIC(20, 4) NOT NULL CHECK (deduct_total >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_points_admin_adjustment_batches_created
    ON points_admin_adjustment_batches(created_at DESC, id DESC);
