-- 备份策略与产物生命周期策略的版本历史 + 编辑权限。
--
-- 背景：两张策略表（backup_policies / lifecycle_policies）各只有一行 id='default'，
-- 里面的 owner_team / owner_contact 是 V022 / V023 播种的占位值（platform-ops /
-- platform-ops@helix.local），页面只能读、改不了。这里让它们变成可编辑并留版本历史。
--
-- 设计取舍：**不新建两张按字段展开的版本表**，而是共用一张 append-only 的版本表，
-- 每次修改把整份策略快照存成 jsonb。原因是这两张表字段完全不同，展开成两张表要写两套
-- 仓储/服务/校验，而版本历史本身是「只写一次、整份读回」的用法，jsonb 快照刚好贴合。
-- 当前生效值仍留在原表（backup_policies.retention_days 等读取路径完全不变），
-- 这样备份保留期清理这类既有逻辑不受影响。
--
-- 回滚不做「删版本、改指针」，而是把历史版本重新应用一遍并追加一条**新版本**，
-- 历史因此始终是追加式的，能看出「谁在什么时候退回到了哪一版」。

CREATE TABLE IF NOT EXISTS admin_policy_versions (
    id VARCHAR(120) PRIMARY KEY,
    -- 'backup' | 'lifecycle'，与 AdminPolicyKind 的 key 对应。
    policy_key VARCHAR(40) NOT NULL,
    version_no INTEGER NOT NULL CHECK (version_no > 0),
    -- 该版本的完整策略快照（camelCase，与接口字段一致）。
    payload JSONB NOT NULL,
    created_by VARCHAR(80) REFERENCES users(id),
    reason VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (policy_key, version_no)
);

CREATE INDEX IF NOT EXISTS ix_admin_policy_versions_history
    ON admin_policy_versions(policy_key, version_no DESC);

INSERT INTO permissions (code, name)
VALUES ('ADMIN_BACKUP_POLICY_MANAGE', '编辑备份策略'),
       ('ADMIN_LIFECYCLE_POLICY_MANAGE', '编辑产物生命周期策略')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES ('ADMIN', 'ADMIN_BACKUP_POLICY_MANAGE'),
       ('ADMIN', 'ADMIN_LIFECYCLE_POLICY_MANAGE')
ON CONFLICT DO NOTHING;

UPDATE member_category_policy_versions policy
SET role_set = policy.role_set || '["ADMIN_BACKUP_POLICY_MANAGE", "ADMIN_LIFECYCLE_POLICY_MANAGE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (policy.role_set @> '["ADMIN_BACKUP_POLICY_MANAGE"]'::jsonb);

-- 把两处当前值播种成 v1，让历史从第一天起就有基线可比。
INSERT INTO admin_policy_versions (id, policy_key, version_no, payload, reason)
SELECT 'apv_backup_v1', 'backup', 1,
       jsonb_build_object(
           'rpoMinutes', rpo_minutes,
           'rtoMinutes', rto_minutes,
           'retentionDays', retention_days,
           'ownerTeam', owner_team,
           'ownerContact', owner_contact),
       '初始化：迁移自 V022 播种值'
FROM backup_policies WHERE id = 'default'
ON CONFLICT (policy_key, version_no) DO NOTHING;

INSERT INTO admin_policy_versions (id, policy_key, version_no, payload, reason)
SELECT 'apv_lifecycle_v1', 'lifecycle', 1,
       jsonb_build_object(
           'resultRetentionDays', result_retention_days,
           'logRetentionDays', log_retention_days,
           'reportRetentionDays', report_retention_days,
           'tempRetentionHours', temp_retention_hours,
           'ownerTeam', owner_team,
           'ownerContact', owner_contact),
       '初始化：迁移自 V023 播种值'
FROM lifecycle_policies WHERE id = 'default'
ON CONFLICT (policy_key, version_no) DO NOTHING;
