-- 备份/恢复页的「执行」权限。
--
-- 背景：备份恢复页原本只读（ADMIN_BACKUP_READ），备份只能靠 helix.backup.enabled=true 的定时器产生；
-- 而备份、存储巡检、恢复演练都是低风险运维动作，不该为了跑一次备份去改环境变量重启应用。
-- 因此把「执行动作」单独拆成一个权限码：
--   ADMIN_BACKUP_OPERATE —— 手动触发备份 / 存储巡检 / 恢复演练
-- 恢复**生产库**仍是人工手册，不在这个权限范围内。
--
-- 权限实际生效靠人员类别的 role_set（沿用 V042/V062/V064 的做法）：只写 permissions/role_permissions 不生效。

INSERT INTO permissions (code, name)
VALUES ('ADMIN_BACKUP_OPERATE', '执行备份与巡检')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_BACKUP_OPERATE')
ON CONFLICT DO NOTHING;

-- 补进 ADMIN 人员类别的 role_set。
UPDATE member_category_policy_versions policy
SET role_set = policy.role_set || '["ADMIN_BACKUP_OPERATE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (policy.role_set @> '["ADMIN_BACKUP_OPERATE"]'::jsonb);
