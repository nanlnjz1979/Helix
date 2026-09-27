-- 为人员类别功能上线前创建的用户补齐默认类别，不覆盖已有分配。
INSERT INTO user_member_categories
    (user_id, category_id, assigned_at, assigned_by, effective_at)
SELECT
    u.id,
    category.id,
    CURRENT_TIMESTAMP,
    'migration_v040',
    CURRENT_TIMESTAMP
FROM users u
JOIN member_categories category
  ON category.code = 'STRATEGY_USER'
 AND category.status = 'active'
 AND category.policy_version_id IS NOT NULL
WHERE NOT EXISTS (
    SELECT 1
    FROM user_member_categories existing
    WHERE existing.user_id = u.id
)
ON CONFLICT (user_id) DO NOTHING;
