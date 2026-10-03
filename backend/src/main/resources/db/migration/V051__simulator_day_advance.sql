INSERT INTO permissions (code, name) VALUES
    ('SIMULATOR_READ', '读取本人模拟交易会话'),
    ('SIMULATOR_WRITE', '创建和推进模拟交易会话')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES
    ('STRATEGY_USER', 'SIMULATOR_READ'),
    ('STRATEGY_USER', 'SIMULATOR_WRITE')
ON CONFLICT DO NOTHING;

UPDATE member_category_policy_versions policy
SET role_set = COALESCE(policy.role_set, '[]'::jsonb) || '["SIMULATOR_READ"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'STRATEGY_USER'
  AND NOT (COALESCE(policy.role_set, '[]'::jsonb) @> '["SIMULATOR_READ"]'::jsonb);

UPDATE member_category_policy_versions policy
SET role_set = COALESCE(policy.role_set, '[]'::jsonb) || '["SIMULATOR_WRITE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'STRATEGY_USER'
  AND NOT (COALESCE(policy.role_set, '[]'::jsonb) @> '["SIMULATOR_WRITE"]'::jsonb);

CREATE TABLE IF NOT EXISTS simulator_sessions (
    id VARCHAR(80) PRIMARY KEY,
    owner_id VARCHAR(80) NOT NULL,
    strategy_version_id VARCHAR(80) NOT NULL,
    source_backtest_run_id VARCHAR(80) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('CREATED', 'RUNNING', 'PAUSED', 'STOPPED')),
    entry_point VARCHAR(40) NOT NULL,
    dataset_json JSONB NOT NULL,
    symbols_json JSONB NOT NULL,
    cost_model_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    risk_rule_set_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    strategy_code TEXT NOT NULL,
    strategy_code_hash VARCHAR(200) NOT NULL,
    initial_capital NUMERIC(20, 4) NOT NULL,
    start_date DATE NOT NULL,
    asof_date DATE,
    portfolio_state_json JSONB NOT NULL,
    portfolio_state_version BIGINT NOT NULL DEFAULT 0,
    qwesdk_version VARCHAR(40) NOT NULL,
    agreement_version VARCHAR(40) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_simulator_sessions_owner_updated
    ON simulator_sessions (owner_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_simulator_sessions_status_asof
    ON simulator_sessions (status, asof_date);

CREATE TABLE IF NOT EXISTS simulator_day_advances (
    id VARCHAR(80) PRIMARY KEY,
    session_id VARCHAR(80) NOT NULL REFERENCES simulator_sessions(id),
    trade_date DATE NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    request_json JSONB NOT NULL,
    gateway_request_id VARCHAR(200),
    celery_task_id VARCHAR(200),
    error_code VARCHAR(80),
    result_summary_json JSONB,
    portfolio_state_version_before BIGINT NOT NULL,
    portfolio_state_version_after BIGINT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_simulator_day_advances_succeeded
    ON simulator_day_advances (session_id, trade_date)
    WHERE status = 'SUCCEEDED';

CREATE TABLE IF NOT EXISTS simulator_trades (
    id VARCHAR(80) NOT NULL,
    session_id VARCHAR(80) NOT NULL REFERENCES simulator_sessions(id),
    advance_id VARCHAR(80) NOT NULL REFERENCES simulator_day_advances(id),
    trade_date DATE NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    side VARCHAR(8) NOT NULL CHECK (side IN ('buy', 'sell')),
    quantity NUMERIC(20, 4) NOT NULL,
    price NUMERIC(20, 8) NOT NULL,
    commission NUMERIC(20, 8),
    tax NUMERIC(20, 8),
    transfer_fee NUMERIC(20, 8),
    executed_at TIMESTAMPTZ,
    raw_json JSONB,
    PRIMARY KEY (session_id, id)
);

CREATE INDEX IF NOT EXISTS idx_simulator_trades_session_date
    ON simulator_trades (session_id, trade_date DESC, id);

CREATE TABLE IF NOT EXISTS simulator_position_snapshots (
    session_id VARCHAR(80) NOT NULL REFERENCES simulator_sessions(id),
    trade_date DATE NOT NULL,
    symbol VARCHAR(32) NOT NULL,
    quantity NUMERIC(20, 4) NOT NULL,
    avg_cost NUMERIC(20, 8) NOT NULL,
    market_price NUMERIC(20, 8),
    market_value NUMERIC(20, 8),
    PRIMARY KEY (session_id, trade_date, symbol)
);

CREATE TABLE IF NOT EXISTS simulator_equity_curve (
    session_id VARCHAR(80) NOT NULL REFERENCES simulator_sessions(id),
    trade_date DATE NOT NULL,
    cash NUMERIC(20, 4) NOT NULL,
    position_value NUMERIC(20, 4) NOT NULL,
    total_value NUMERIC(20, 4) NOT NULL,
    daily_return NUMERIC(20, 10),
    PRIMARY KEY (session_id, trade_date)
);

CREATE TABLE IF NOT EXISTS simulator_risk_events (
    id VARCHAR(80) PRIMARY KEY,
    session_id VARCHAR(80) NOT NULL REFERENCES simulator_sessions(id),
    advance_id VARCHAR(80),
    severity VARCHAR(16) NOT NULL,
    message TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
