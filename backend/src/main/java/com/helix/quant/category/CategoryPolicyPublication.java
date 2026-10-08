package com.helix.quant.category;

import java.time.OffsetDateTime;

/**
 * 人员类别策略发布记录。
 *
 * @param previousPolicyVersionId 发布前该类别的策略版本（审计用）
 * @param categoryStatus          发布后类别状态（固定为 active）
 * @param replayed                true 表示本次为幂等回放（未新建记录），控制器据此返回 200 而非 201
 */
public record CategoryPolicyPublication(
        String id,
        String categoryId,
        String policyVersionId,
        String previousPolicyVersionId,
        String actorId,
        String idempotencyKey,
        String reason,
        String categoryStatus,
        OffsetDateTime publishedAt,
        boolean replayed) {

    /** 返回同一记录但标记为幂等回放（replayed=true）。 */
    public CategoryPolicyPublication asReplay() {
        return new CategoryPolicyPublication(id, categoryId, policyVersionId, previousPolicyVersionId,
                actorId, idempotencyKey, reason, categoryStatus, publishedAt, true);
    }
}
