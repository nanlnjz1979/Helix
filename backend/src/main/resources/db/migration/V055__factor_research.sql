INSERT INTO permissions (code, name) VALUES
    ('FACTOR_RESEARCH_READ', '读取因子研究'),
    ('FACTOR_RESEARCH_CREATE', '创建因子研究')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
SELECT role_code, permission_code
FROM (VALUES
    ('STRATEGY_USER', 'FACTOR_RESEARCH_READ'),
    ('STRATEGY_USER', 'FACTOR_RESEARCH_CREATE'),
    ('QUANT_RESEARCHER', 'FACTOR_RESEARCH_READ'),
    ('QUANT_RESEARCHER', 'FACTOR_RESEARCH_CREATE'),
    ('ADMIN', 'FACTOR_RESEARCH_READ'),
    ('ADMIN', 'FACTOR_RESEARCH_CREATE')
) AS defaults(role_code, permission_code)
WHERE EXISTS (SELECT 1 FROM roles WHERE roles.code = defaults.role_code)
ON CONFLICT DO NOTHING;

UPDATE member_category_policy_versions policy
SET role_set = (
    SELECT jsonb_agg(DISTINCT permission ORDER BY permission)
    FROM (
        SELECT jsonb_array_elements_text(COALESCE(policy.role_set, '[]'::jsonb)) AS permission
        UNION ALL
        SELECT jsonb_array_elements_text('["FACTOR_RESEARCH_READ", "FACTOR_RESEARCH_CREATE"]'::jsonb)
    ) permissions
)
WHERE EXISTS (
    SELECT 1 FROM member_categories category
    WHERE category.id = policy.category_id AND category.code IN ('STRATEGY_USER', 'QUANT_RESEARCHER', 'ADMIN')
);

CREATE TABLE factor_definitions (
    factor_id VARCHAR(80) PRIMARY KEY,
    owner_id VARCHAR(80) REFERENCES users(id) ON DELETE CASCADE,
    slug VARCHAR(120) NOT NULL,
    name VARCHAR(160) NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    is_builtin BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (is_builtin = (owner_id IS NULL))
);

CREATE UNIQUE INDEX ux_factor_builtin_slug ON factor_definitions(slug) WHERE is_builtin;
CREATE UNIQUE INDEX ux_factor_owner_slug ON factor_definitions(owner_id, slug) WHERE NOT is_builtin;
CREATE INDEX ix_factor_owner_created ON factor_definitions(owner_id, created_at DESC);

CREATE TABLE factor_versions (
    version_id VARCHAR(80) PRIMARY KEY,
    factor_id VARCHAR(80) NOT NULL REFERENCES factor_definitions(factor_id) ON DELETE CASCADE,
    version_no INTEGER NOT NULL CHECK (version_no > 0),
    expression_json JSONB NOT NULL,
    dependencies JSONB NOT NULL,
    direction VARCHAR(16) NOT NULL CHECK (direction IN ('ascending', 'descending')),
    allowed_usage JSONB NOT NULL,
    content_hash VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (factor_id, version_no),
    UNIQUE (factor_id, content_hash)
);

CREATE INDEX ix_factor_versions_latest ON factor_versions(factor_id, version_no DESC);

CREATE TABLE factor_research_runs (
    run_id VARCHAR(80) PRIMARY KEY,
    owner_id VARCHAR(80) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    factor_version_id VARCHAR(80) NOT NULL REFERENCES factor_versions(version_id),
    factor_hash VARCHAR(80) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    request_snapshot JSONB NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('created', 'queued', 'running', 'cancelling', 'succeeded', 'failed', 'cancelled')),
    progress INTEGER NOT NULL DEFAULT 0 CHECK (progress BETWEEN 0 AND 100),
    stage VARCHAR(80) NOT NULL DEFAULT 'created',
    gateway_request_id VARCHAR(100),
    celery_task_id VARCHAR(100),
    callback_sequence BIGINT NOT NULL DEFAULT 0,
    warnings JSONB NOT NULL DEFAULT '[]'::jsonb,
    summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    result JSONB,
    error_code VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, idempotency_key)
);

CREATE INDEX ix_factor_runs_owner_created ON factor_research_runs(owner_id, created_at DESC, run_id DESC);
CREATE INDEX ix_factor_runs_status_updated ON factor_research_runs(status, updated_at);

CREATE TABLE factor_research_callbacks (
    callback_id VARCHAR(180) PRIMARY KEY,
    run_id VARCHAR(80) NOT NULL REFERENCES factor_research_runs(run_id) ON DELETE CASCADE,
    sequence BIGINT NOT NULL CHECK (sequence > 0),
    callback_type VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (run_id, sequence)
);

INSERT INTO factor_definitions (factor_id, owner_id, slug, name, description, is_builtin)
VALUES
    ('factor_momentum_20', NULL, 'momentum_20', '20 日动量', '收盘价相对 20 个交易日前的变化率', TRUE),
    ('factor_momentum_60', NULL, 'momentum_60', '60 日动量', '收盘价相对 60 个交易日前的变化率', TRUE),
    ('factor_reversal_1', NULL, 'reversal_1', '1 日反转', '最近一个交易日收益率取反', TRUE),
    ('factor_reversal_5', NULL, 'reversal_5', '5 日反转', '最近 5 个交易日变化率取反', TRUE),
    ('factor_volatility_20', NULL, 'volatility_20', '20 日波动率', '日收益率过去 20 个交易日样本标准差', TRUE),
    ('factor_avg_amount_20', NULL, 'avg_amount_20', '20 日平均成交额', '过去 20 个交易日平均成交额', TRUE),
    ('factor_avg_turnover_20', NULL, 'avg_turnover_20', '20 日平均换手率', '过去 20 个交易日平均换手率', TRUE)
ON CONFLICT (factor_id) DO NOTHING;

INSERT INTO factor_versions (version_id, factor_id, version_no, expression_json, dependencies, direction, allowed_usage, content_hash)
VALUES
    ('factor_momentum_20_v1', 'factor_momentum_20', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"close"},"right":{"op":"lag","value":{"op":"field","name":"close"},"window":20}},"right":{"op":"literal","value":1.0}}', '["close"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-momentum-20-v1'),
    ('factor_momentum_60_v1', 'factor_momentum_60', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"close"},"right":{"op":"lag","value":{"op":"field","name":"close"},"window":60}},"right":{"op":"literal","value":1.0}}', '["close"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-momentum-60-v1'),
    ('factor_reversal_1_v1', 'factor_reversal_1', 1, '{"op":"negative","value":{"op":"field","name":"returns"}}', '["returns"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-reversal-1-v1'),
    ('factor_reversal_5_v1', 'factor_reversal_5', 1, '{"op":"negative","value":{"op":"sub","left":{"op":"div","left":{"op":"field","name":"close"},"right":{"op":"lag","value":{"op":"field","name":"close"},"window":5}},"right":{"op":"literal","value":1.0}}}', '["close"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-reversal-5-v1'),
    ('factor_volatility_20_v1', 'factor_volatility_20', 1, '{"op":"rolling_std","value":{"op":"field","name":"returns"},"window":20}', '["returns"]', 'ascending', '["historical_evaluation"]', 'sha256:builtin-volatility-20-v1'),
    ('factor_avg_amount_20_v1', 'factor_avg_amount_20', 1, '{"op":"rolling_mean","value":{"op":"field","name":"amount"},"window":20}', '["amount"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-avg-amount-20-v1'),
    ('factor_avg_turnover_20_v1', 'factor_avg_turnover_20', 1, '{"op":"rolling_mean","value":{"op":"field","name":"turnover"},"window":20}', '["turnover"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-avg-turnover-20-v1')
ON CONFLICT (version_id) DO NOTHING;
