package com.helix.quant.entitlement;

import java.util.List;
import java.util.Map;

public record EntitlementSummary(
        MemberCategorySummary category,
        int policyVersion,
        List<String> permissions,
        Map<String, Object> limits,
        Map<String, Object> pricing,
        List<EntitlementOverrideSummary> overrides) {

    public EntitlementSummary(String categoryCode, String categoryName, int policyVersion,
                              List<String> permissions, Map<String, Object> limits,
                              Map<String, Object> pricing, List<EntitlementOverrideSummary> overrides) {
        this(new MemberCategorySummary(categoryCode, categoryName), policyVersion,
                permissions, limits, pricing, overrides);
    }
}
