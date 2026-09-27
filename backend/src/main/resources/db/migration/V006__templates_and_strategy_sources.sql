CREATE TABLE IF NOT EXISTS templates (
    id VARCHAR(80) PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    category VARCHAR(80),
    author_id VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE strategy_versions
    ADD COLUMN IF NOT EXISTS template_version_id VARCHAR(80);

CREATE TABLE IF NOT EXISTS template_versions (
    id VARCHAR(80) PRIMARY KEY,
    template_id VARCHAR(80) NOT NULL REFERENCES templates(id),
    version_no INTEGER NOT NULL CHECK (version_no > 0),
    status VARCHAR(32) NOT NULL CHECK (status IN ('draft', 'reviewing', 'published', 'rejected', 'offline')),
    language VARCHAR(32) NOT NULL,
    sdk_type VARCHAR(64) NOT NULL,
    minimum_sdk_version VARCHAR(80) NOT NULL,
    risk_level VARCHAR(32) NOT NULL,
    code_hash VARCHAR(200) NOT NULL,
    parameter_schema JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (template_id, version_no)
);

CREATE INDEX IF NOT EXISTS ix_template_versions_status
    ON template_versions (status, created_at DESC);

ALTER TABLE strategy_versions
    ADD CONSTRAINT fk_strategy_versions_template_version
    FOREIGN KEY (template_version_id) REFERENCES template_versions(id);
