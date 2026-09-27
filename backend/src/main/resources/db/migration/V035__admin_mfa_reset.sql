INSERT INTO permissions (code, name)
VALUES ('ADMIN_MFA_RESET', '重置用户多因素认证')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_MFA_RESET')
ON CONFLICT DO NOTHING;

INSERT INTO member_category_policy_versions (
    id, category_id, version_no, role_set, entitlement_definition, pricing_definition, effective_at
)
SELECT
    'mcpv_admin_2',
    category.id,
    2,
    current_policy.role_set || '["ADMIN_MFA_RESET"]'::jsonb,
    current_policy.entitlement_definition,
    current_policy.pricing_definition,
    CURRENT_TIMESTAMP
FROM member_categories category
JOIN member_category_policy_versions current_policy
  ON current_policy.id = category.policy_version_id
WHERE category.code = 'ADMIN'
  AND NOT EXISTS (
      SELECT 1
      FROM member_category_policy_versions existing_policy
      WHERE existing_policy.category_id = category.id
        AND existing_policy.version_no = 2
  );

UPDATE member_categories category
SET policy_version_id = next_policy.id,
    status = 'active'
FROM member_category_policy_versions next_policy
WHERE category.code = 'ADMIN'
  AND next_policy.category_id = category.id
  AND next_policy.version_no = 2;
