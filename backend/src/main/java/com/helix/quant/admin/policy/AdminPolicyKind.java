package com.helix.quant.admin.policy;

import java.util.List;

/**
 * 可版本化的管理策略种类。
 *
 * <p>两类策略各只有一行（{@code id='default'}），字段完全不同，所以这里只描述「叫什么、
 * 写哪张表、哪些字段是必须为正的整数」；具体 SQL 仍按种类显式书写，不做字段名反射式的拼接。</p>
 *
 * @param key                  对外标识，同时是 {@code admin_policy_versions.policy_key}
 * @param table                当前生效值所在的表
 * @param positiveIntegerFields 必须存在且为正整数的数值字段（接口 camelCase 名）
 */
public enum AdminPolicyKind {
    BACKUP("backup", "backup_policies", List.of("rpoMinutes", "rtoMinutes", "retentionDays")),
    LIFECYCLE("lifecycle", "lifecycle_policies",
            List.of("resultRetentionDays", "logRetentionDays", "reportRetentionDays", "tempRetentionHours"));

    private final String key;
    private final String table;
    private final List<String> positiveIntegerFields;

    AdminPolicyKind(String key, String table, List<String> positiveIntegerFields) {
        this.key = key;
        this.table = table;
        this.positiveIntegerFields = positiveIntegerFields;
    }

    public String key() {
        return key;
    }

    public String table() {
        return table;
    }

    public List<String> positiveIntegerFields() {
        return positiveIntegerFields;
    }

    /** 按 key 解析种类，未知 key 返回 {@link #BACKUP} 之外的空值由调用方处理。 */
    public static java.util.Optional<AdminPolicyKind> fromKey(String key) {
        for (AdminPolicyKind kind : values()) {
            if (kind.key.equals(key)) {
                return java.util.Optional.of(kind);
            }
        }
        return java.util.Optional.empty();
    }
}
