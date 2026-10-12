-- 策略分类（管理端维护的分类体系）。
--
-- 背景：管理后台一直有一个「策略类型管理」页面，但它调用的 /api/v1/categories 系列接口后端从未实现过，
-- 页面假设的父子层级 / 标签 / 策略关联数据模型在数据库里也不存在（strategies 只有一个扁平的 strategy_type 字段）。
-- 这个迁移把该模型真正建起来。
--
-- 设计取舍：
--   * 层级用自引用 parent_id 表达，深度不限制；环路由服务层校验（DB 层要拦环得上触发器，不划算），
--     这里只用 CHECK 拦掉「自己是自己的父级」这种最直接的错误。
--   * 同一父级下类别名不重复（大小写不敏感）。根级用 COALESCE(parent_id, '') 参与索引，NULL 之间不互相冲突。
--   * 标签单独建表而不是塞 JSONB：需要按标签反查类别、也需要去重后的标签全集，规范化更直接。
--   * 策略关联是「一个策略可属于多个类别」的多对多；删类别或删策略时关联随之消失（ON DELETE CASCADE），
--     但策略本身是软删除（deleted_at），所以正常删除策略不会触发级联。

CREATE TABLE IF NOT EXISTS strategy_categories (
    id VARCHAR(80) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    description TEXT,
    parent_id VARCHAR(80) REFERENCES strategy_categories(id),
    -- 可见性预留：目前没有面向普通用户的分类浏览入口，该字段暂无消费方。
    visibility VARCHAR(16) NOT NULL DEFAULT 'public' CHECK (visibility IN ('public', 'private')),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT strategy_categories_not_self_parent CHECK (parent_id IS NULL OR parent_id <> id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_strategy_categories_parent_name
    ON strategy_categories (COALESCE(parent_id, ''), LOWER(name));

CREATE INDEX IF NOT EXISTS ix_strategy_categories_parent
    ON strategy_categories (parent_id);

CREATE TABLE IF NOT EXISTS strategy_category_tags (
    category_id VARCHAR(80) NOT NULL REFERENCES strategy_categories(id) ON DELETE CASCADE,
    tag VARCHAR(60) NOT NULL,
    PRIMARY KEY (category_id, tag)
);

CREATE INDEX IF NOT EXISTS ix_strategy_category_tags_tag
    ON strategy_category_tags (tag);

CREATE TABLE IF NOT EXISTS strategy_category_assignments (
    strategy_id VARCHAR(80) NOT NULL REFERENCES strategies(id) ON DELETE CASCADE,
    category_id VARCHAR(80) NOT NULL REFERENCES strategy_categories(id) ON DELETE CASCADE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    assigned_by VARCHAR(80) REFERENCES users(id),
    PRIMARY KEY (strategy_id, category_id)
);

CREATE INDEX IF NOT EXISTS ix_strategy_category_assignments_category
    ON strategy_category_assignments (category_id);

-- 分类管理权限：与「发布人员类别策略」分开，因为那是权益/计费口径，跟策略分类不是一回事。
INSERT INTO permissions (code, name)
VALUES ('ADMIN_STRATEGY_CATEGORY_MANAGE', '管理策略分类')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_STRATEGY_CATEGORY_MANAGE')
ON CONFLICT DO NOTHING;

-- 权限实际生效靠类别策略的 role_set，这里同步补进 ADMIN 类别（沿用 V042 的做法）。
UPDATE member_category_policy_versions policy
SET role_set = policy.role_set || '["ADMIN_STRATEGY_CATEGORY_MANAGE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (policy.role_set @> '["ADMIN_STRATEGY_CATEGORY_MANAGE"]'::jsonb);
