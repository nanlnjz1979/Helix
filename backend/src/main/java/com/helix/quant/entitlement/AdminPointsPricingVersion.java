package com.helix.quant.entitlement;

import java.time.OffsetDateTime;

/**
 * 计费规则的单个版本快照。
 *
 * @param status      版本状态：{@code draft}（草稿）或 {@code published}（已发布）
 * @param effectiveAt 生效时间；草稿为 null
 * @param replayed    是否由幂等键命中回放（true 表示本次请求未新建版本）
 */
public record AdminPointsPricingVersion(
        String policyVersionId,
        String categoryId,
        int versionNo,
        String status,
        AdminPointsPricingRule rule,
        OffsetDateTime createdAt,
        OffsetDateTime effectiveAt,
        boolean replayed) {

    /** 返回同一版本但标记为幂等回放，供重复请求的响应使用。 */
    public AdminPointsPricingVersion asReplay() {
        return new AdminPointsPricingVersion(policyVersionId, categoryId, versionNo, status,
                rule, createdAt, effectiveAt, true);
    }
}
