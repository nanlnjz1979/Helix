package com.helix.quant.entitlement;

import java.util.List;
import java.util.Optional;

/**
 * 计费规则持久化边界（{@code member_category_policy_versions}）。
 *
 * <p>规则按「类别 + 版本号」保存为不可变版本：草稿以 {@code effective_at IS NULL} 标识，
 * 发布后才写入生效时间。创建草稿要求 Idempotency-Key 幂等，避免重复提交产生多份草稿。</p>
 */
public interface AdminPointsPricingRepository {
    /** 列出所有未禁用类别的计费概要（按类别编码排序）。 */
    List<AdminPointsPricingSummary> findAll();

    /** 查询单个类别的计费概要；类别不存在时抛 {@link AdminPointsPricingException}。 */
    AdminPointsPricingSummary find(String categoryId);

    /** 按幂等键查已创建的草稿版本，用于重复请求回放。 */
    Optional<AdminPointsPricingVersion> findByIdempotency(String categoryId, String idempotencyKey);

    /** 为类别创建一份新版本号的计费规则草稿，并写审计日志。 */
    AdminPointsPricingVersion createDraft(String actorId, String categoryId, String idempotencyKey,
                                          String reason, AdminPointsPricingRule rule);
}
