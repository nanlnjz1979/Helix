CREATE TABLE IF NOT EXISTS admin_bootstrap_guard (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    bootstrapped_at TIMESTAMPTZ
);

INSERT INTO admin_bootstrap_guard (id)
VALUES (1)
ON CONFLICT (id) DO NOTHING;

CREATE UNIQUE INDEX IF NOT EXISTS ux_users_email_lower
    ON users (LOWER(email));

INSERT INTO permissions (code, name) VALUES
    ('ADMIN_OVERVIEW_READ', '读取管理员运营总览'),
    ('ADMIN_ALERTS_READ', '读取管理员告警'),
    ('ADMIN_ENTITLEMENT_QUALITY_READ', '读取授权质量'),
    ('ADMIN_AUDIT_READ', '读取审计日志'),
    ('ADMIN_CATEGORY_POLICY_PUBLISH', '发布人员类别策略'),
    ('ADMIN_POINTS_ADJUST', '调整用户积分'),
    ('ADMIN_BACKUP_READ', '读取备份状态'),
    ('ADMIN_LIFECYCLE_READ', '读取生命周期状态'),
    ('ADMIN_USER_READ', '读取用户管理信息'),
    ('ADMIN_USER_MANAGE', '管理用户状态与人员类别'),
    ('ADMIN_SESSION_REVOKE', '撤销用户会话'),
    ('ADMIN_PASSWORD_RESET', '发起用户密码重置'),
    ('ADMIN_ROLE_MANAGE', '管理管理员角色')
ON CONFLICT (code) DO NOTHING;

INSERT INTO roles (code, name)
VALUES ('ADMIN', '平台管理员')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
SELECT 'ADMIN', code
FROM permissions
WHERE code IN (
    'ADMIN_OVERVIEW_READ',
    'ADMIN_ALERTS_READ',
    'ADMIN_ENTITLEMENT_QUALITY_READ',
    'ADMIN_AUDIT_READ',
    'ADMIN_CATEGORY_POLICY_PUBLISH',
    'ADMIN_POINTS_ADJUST',
    'ADMIN_BACKUP_READ',
    'ADMIN_LIFECYCLE_READ',
    'ADMIN_USER_READ',
    'ADMIN_USER_MANAGE',
    'ADMIN_SESSION_REVOKE',
    'ADMIN_PASSWORD_RESET',
    'ADMIN_ROLE_MANAGE'
)
ON CONFLICT DO NOTHING;

INSERT INTO member_categories (id, code, name, status, is_system)
VALUES ('cat_admin', 'ADMIN', '平台管理员', 'active', TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO member_category_policy_versions (
    id, category_id, version_no, role_set, entitlement_definition, pricing_definition, effective_at
)
SELECT
    'mcpv_admin_1',
    id,
    1,
    '["ADMIN_OVERVIEW_READ", "ADMIN_ALERTS_READ", "ADMIN_ENTITLEMENT_QUALITY_READ",
      "ADMIN_AUDIT_READ", "ADMIN_CATEGORY_POLICY_PUBLISH", "ADMIN_POINTS_ADJUST",
      "ADMIN_BACKUP_READ", "ADMIN_LIFECYCLE_READ", "ADMIN_USER_READ",
      "ADMIN_USER_MANAGE", "ADMIN_SESSION_REVOKE", "ADMIN_PASSWORD_RESET",
      "ADMIN_ROLE_MANAGE"]'::jsonb,
    '{"maxConcurrentBacktests": 10, "maxDailyBacktests": 100, "maxDateRangeDays": 36500}'::jsonb,
    '{"basePoints": 0, "minimumPoints": 0, "quoteTtlSeconds": 300}'::jsonb,
    CURRENT_TIMESTAMP
FROM member_categories
WHERE code = 'ADMIN'
  AND NOT EXISTS (
      SELECT 1
      FROM member_category_policy_versions existing_policy
      WHERE existing_policy.category_id = member_categories.id
        AND existing_policy.version_no = 1
  )
  AND NOT EXISTS (
      SELECT 1
      FROM member_category_policy_versions existing_id
      WHERE existing_id.id = 'mcpv_admin_1'
  );

UPDATE member_categories
SET is_system = TRUE,
    status = 'active',
    policy_version_id = COALESCE(member_categories.policy_version_id, policy.id)
FROM member_category_policy_versions policy
WHERE member_categories.code = 'ADMIN'
  AND policy.category_id = member_categories.id
  AND policy.version_no = 1;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM member_categories
        WHERE code = 'ADMIN'
          AND status = 'active'
          AND is_system = TRUE
          AND policy_version_id IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'ADMIN member category bootstrap state is incomplete';
    END IF;
END $$;
