ALTER TABLE member_category_policy_versions
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(80) REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS creation_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS creation_idempotency_key VARCHAR(160);

CREATE UNIQUE INDEX IF NOT EXISTS ux_category_policy_creation_idempotency
    ON member_category_policy_versions(category_id, creation_idempotency_key)
    WHERE creation_idempotency_key IS NOT NULL;

INSERT INTO permissions (code, name)
VALUES ('ADMIN_POINTS_PRICING_MANAGE', '管理积分计费规则')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_POINTS_PRICING_MANAGE')
ON CONFLICT DO NOTHING;

UPDATE member_category_policy_versions policy
SET role_set = policy.role_set || '["ADMIN_POINTS_PRICING_MANAGE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (policy.role_set @> '["ADMIN_POINTS_PRICING_MANAGE"]'::jsonb);
