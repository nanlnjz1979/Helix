CREATE TABLE IF NOT EXISTS dataset_versions (
    id VARCHAR(80) NOT NULL,
    version VARCHAR(80) NOT NULL,
    manifest_hash VARCHAR(200) NOT NULL,
    adjustment_mode VARCHAR(32) NOT NULL,
    coverage_start DATE NOT NULL,
    coverage_end DATE NOT NULL,
    quality_status VARCHAR(32) NOT NULL CHECK (quality_status IN ('ready', 'warning', 'blocked')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id, version),
    CHECK (coverage_start <= coverage_end)
);
