CREATE TABLE IF NOT EXISTS strategy_versions (
    id VARCHAR(80) PRIMARY KEY,
    strategy_id VARCHAR(80) NOT NULL,
    version_no INTEGER NOT NULL CHECK (version_no > 0),
    code_hash VARCHAR(200) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('draft', 'published', 'archived')),
    parameter_schema JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (strategy_id, version_no)
);
