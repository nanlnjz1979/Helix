package com.helix.quant.entitlement;

import java.util.List;

/**
 * 某类别的计费规则概览。
 *
 * @param current 当前生效版本；类别无生效策略时为 null
 * @param drafts  待发布的草稿版本（最多 10 个，按版本号倒序）
 */
public record AdminPointsPricingSummary(
        String categoryId,
        String categoryCode,
        String categoryName,
        AdminPointsPricingVersion current,
        List<AdminPointsPricingVersion> drafts) {
}
