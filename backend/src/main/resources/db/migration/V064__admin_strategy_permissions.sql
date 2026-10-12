-- 策略管理页重建所需的两个权限。
--
-- 背景：「策略管理」页要读**全平台**策略（现有 /api/v1/strategies 是按 owner 隔离的），
-- 还要加载「策略分类」列表做筛选项；而分类接口目前连 GET 都只认 ADMIN_STRATEGY_CATEGORY_MANAGE，
-- 会把"只想看策略"的管理员逼着拿分类**写**权限。这里把只读权限拆出来：
--   ADMIN_STRATEGY_READ          —— 读取全平台策略列表/详情
--   ADMIN_STRATEGY_CATEGORY_READ —— 只读策略分类（分类增删改仍只认 ADMIN_STRATEGY_CATEGORY_MANAGE）
--
-- 权限实际生效靠人员类别的 role_set（沿用 V042/V062 的做法）：只写 permissions/role_permissions 不生效。

INSERT INTO permissions (code, name)
VALUES ('ADMIN_STRATEGY_READ', '读取全平台策略'),
       ('ADMIN_STRATEGY_CATEGORY_READ', '读取策略分类')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_STRATEGY_READ'),
       ('ADMIN', 'ADMIN_STRATEGY_CATEGORY_READ')
ON CONFLICT DO NOTHING;

-- 补进 ADMIN 人员类别的 role_set。
UPDATE member_category_policy_versions policy
SET role_set = policy.role_set || '["ADMIN_STRATEGY_READ", "ADMIN_STRATEGY_CATEGORY_READ"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (policy.role_set @> '["ADMIN_STRATEGY_READ"]'::jsonb);

-- 已持有分类**管理**权限的类别也要能读分类：拆权限后 GET 若只认 CATEGORY_READ，
-- 这些类别会突然读不了，这里把只读码一并补上，避免回归。
UPDATE member_category_policy_versions policy
SET role_set = policy.role_set || '["ADMIN_STRATEGY_CATEGORY_READ"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND policy.role_set @> '["ADMIN_STRATEGY_CATEGORY_MANAGE"]'::jsonb
  AND NOT (policy.role_set @> '["ADMIN_STRATEGY_CATEGORY_READ"]'::jsonb);
