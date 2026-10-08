package com.helix.quant.entitlement;

import java.util.List;
import java.util.Map;

/**
 * 用户的有效权益快照：类别、策略版本、权限集合、额度与计费定义、命中的覆盖项。
 *
 * <p>{@code limits} 为任意键值（如 maxConcurrentBacktests、maxDailyBacktests、maxDateRangeDays），
 * 具体语义由消费方解释；{@code pricing} 为计费定义。permissions/limits/pricing 均可能为空集合，
 * 调用方需容忍 null 或空值。</p>
 */
public record EntitlementSummary(
        MemberCategorySummary category,
        int policyVersion,
        List<String> permissions,
        Map<String, Object> limits,
        Map<String, Object> pricing,
        List<EntitlementOverrideSummary> overrides) {

    /** 以类别编码/名称构造的便捷构造器。 */
    public EntitlementSummary(String categoryCode, String categoryName, int policyVersion,
                              List<String> permissions, Map<String, Object> limits,
                              Map<String, Object> pricing, List<EntitlementOverrideSummary> overrides) {
        this(new MemberCategorySummary(categoryCode, categoryName), policyVersion,
                permissions, limits, pricing, overrides);
    }
}
