-- 移除「模板类型」（template_types）。
--
-- 背景：它是个「只写不读」的字段——投稿必填、审核页能看到，但模板库（/api/v1/templates）
-- 既不显示也不能按它筛选；词表又与「策略分类」重复（V063 当初就是照它对齐的）。
-- 见《Helix策略类型统一方案》§7。用户决定直接删掉。
--
-- 一并清掉同源的两处：
--   * template_versions.type_id（外键指向 template_types）；
--   * templates.category——它一直只存 typeId，且全仓库无人读。
-- 以及权限 ADMIN_TEMPLATE_TYPE_MANAGE（permissions / role_permissions / 类别 role_set）。

ALTER TABLE template_versions DROP CONSTRAINT IF EXISTS fk_template_versions_type;
ALTER TABLE template_versions DROP COLUMN IF EXISTS type_id;
ALTER TABLE templates DROP COLUMN IF EXISTS category;

DROP TABLE IF EXISTS template_types;

DELETE FROM role_permissions WHERE permission_code = 'ADMIN_TEMPLATE_TYPE_MANAGE';
DELETE FROM permissions WHERE code = 'ADMIN_TEMPLATE_TYPE_MANAGE';

-- role_set 是 JSONB 数组，用 - 运算符按元素删除；只动含该码的行。
UPDATE member_category_policy_versions
SET role_set = role_set - 'ADMIN_TEMPLATE_TYPE_MANAGE'
WHERE role_set @> '["ADMIN_TEMPLATE_TYPE_MANAGE"]'::jsonb;
