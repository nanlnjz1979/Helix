package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EffectiveEntitlementCalculatorTest {
    @Test
    void appliesPermissionAndLimitOverridesWithoutChangingBasePolicy() {
        EntitlementSummary base = new EntitlementSummary(
                "researcher_standard", "量化研究员标准版", 3,
                List.of("STRATEGY_READ", "BACKTEST_CREATE"),
                Map.of("maxConcurrentRuns", 2, "maxDateRangeDays", 3650),
                Map.of("basePoints", 10), List.of());
        EntitlementOverrideSummary override = new EntitlementOverrideSummary(
                "backtest", Map.of(
                        "addPermissions", List.of("BACKTEST_EXPORT"),
                        "removePermissions", List.of("BACKTEST_CREATE"),
                        "limits", Map.of("maxConcurrentRuns", 3),
                        "pricing", Map.of("basePoints", 8)), null, null);

        EntitlementSummary effective = new EffectiveEntitlementCalculator().apply(base, List.of(override));

        assertEquals(List.of("STRATEGY_READ", "BACKTEST_EXPORT"), effective.permissions());
        assertEquals(3, effective.limits().get("maxConcurrentRuns"));
        assertEquals(3650, effective.limits().get("maxDateRangeDays"));
        assertEquals(8, effective.pricing().get("basePoints"));
        assertEquals(List.of(override), effective.overrides());
    }

    @Test
    void ignoresUnknownOverrideValues() {
        EntitlementSummary base = new EntitlementSummary(
                "researcher_standard", "量化研究员标准版", 3,
                List.of("STRATEGY_READ"), Map.of("maxConcurrentRuns", 2), Map.of(), List.of());
        EntitlementOverrideSummary override = new EntitlementOverrideSummary(
                "unknown", Map.of("addPermissions", "not-a-list", "limits", "not-a-map"), null, null);

        EntitlementSummary effective = new EffectiveEntitlementCalculator().apply(base, List.of(override));

        assertEquals(List.of("STRATEGY_READ"), effective.permissions());
        assertEquals(Map.of("maxConcurrentRuns", 2), effective.limits());
    }
}
