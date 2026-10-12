package com.helix.quant.admin.policy;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 一条策略版本快照（append-only）。
 *
 * @param payload   该版本的完整策略值，camelCase，与接口字段一致
 * @param createdBy 操作者用户 ID；由迁移播种的历史版本为 null
 * @param reason    修改原因，仅用于审计展示
 */
public record AdminPolicyVersion(
        String id,
        String policyKey,
        int versionNo,
        Map<String, Object> payload,
        String createdBy,
        String reason,
        OffsetDateTime createdAt) {
}
