CREATE TABLE IF NOT EXISTS strategies (
    id VARCHAR(80) PRIMARY KEY,
    owner_id VARCHAR(80) NOT NULL REFERENCES users(id),
    name VARCHAR(160) NOT NULL,
    strategy_type VARCHAR(80),
    status VARCHAR(32) NOT NULL CHECK (status IN ('draft', 'active', 'archived')),
    current_version_id VARCHAR(80),
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_strategies_owner_updated
    ON strategies (owner_id, updated_at DESC, id DESC)
    WHERE deleted_at IS NULL;

ALTER TABLE strategy_versions
    ADD CONSTRAINT fk_strategy_versions_strategy
    FOREIGN KEY (strategy_id) REFERENCES strategies(id);

ALTER TABLE strategies
    ADD CONSTRAINT fk_strategies_current_version
    FOREIGN KEY (current_version_id) REFERENCES strategy_versions(id);
