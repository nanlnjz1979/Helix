INSERT INTO permissions (code, name) VALUES
    ('STRATEGY_READ', '读取本人策略'),
    ('STRATEGY_WRITE', '编辑本人策略'),
    ('BACKTEST_CREATE', '创建回测'),
    ('BACKTEST_READ', '读取本人回测')
ON CONFLICT (code) DO NOTHING;

INSERT INTO roles (code, name)
VALUES ('STRATEGY_USER', '策略使用者')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES
    ('STRATEGY_USER', 'STRATEGY_READ'),
    ('STRATEGY_USER', 'STRATEGY_WRITE'),
    ('STRATEGY_USER', 'BACKTEST_CREATE'),
    ('STRATEGY_USER', 'BACKTEST_READ')
ON CONFLICT DO NOTHING;

INSERT INTO member_categories (id, code, name, status, is_system)
VALUES ('cat_strategy_user', 'STRATEGY_USER', '策略使用者', 'active', TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO member_category_policy_versions (
    id, category_id, version_no, role_set, entitlement_definition, pricing_definition, effective_at
)
SELECT
    'mcpv_strategy_user_1',
    id,
    1,
    '["STRATEGY_READ", "STRATEGY_WRITE", "BACKTEST_CREATE", "BACKTEST_READ"]'::jsonb,
    '{"maxConcurrentBacktests": 2, "maxDailyBacktests": 20, "maxDateRangeDays": 3650}'::jsonb,
    '{"basePoints": 1, "perDateDayPoints": 0, "perMillionCapitalPoints": 0, "minimumPoints": 1, "quoteTtlSeconds": 300}'::jsonb,
    CURRENT_TIMESTAMP
FROM member_categories
WHERE code = 'STRATEGY_USER'
ON CONFLICT (id) DO NOTHING;

UPDATE member_categories
SET policy_version_id = 'mcpv_strategy_user_1',
    status = 'active'
WHERE code = 'STRATEGY_USER'
  AND policy_version_id IS NULL;
