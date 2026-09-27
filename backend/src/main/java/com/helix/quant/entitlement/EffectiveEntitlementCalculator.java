package com.helix.quant.entitlement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Applies the narrow, auditable override format without allowing arbitrary policy replacement. */
public final class EffectiveEntitlementCalculator {
    public EntitlementSummary apply(EntitlementSummary base, List<EntitlementOverrideSummary> overrides) {
        List<EntitlementOverrideSummary> safeOverrides = overrides == null ? List.of() : List.copyOf(overrides);
        Set<String> permissions = new LinkedHashSet<>(base.permissions() == null ? List.of() : base.permissions());
        Map<String, Object> limits = new LinkedHashMap<>(base.limits() == null ? Map.of() : base.limits());
        Map<String, Object> pricing = new LinkedHashMap<>(base.pricing() == null ? Map.of() : base.pricing());

        for (EntitlementOverrideSummary override : safeOverrides) {
            Map<String, Object> definition = override.definition() == null ? Map.of() : override.definition();
            removeStrings(permissions, definition.get("removePermissions"));
            addStrings(permissions, definition.get("addPermissions"));
            mergeMap(limits, definition.get("limits"));
            mergeMap(pricing, definition.get("pricing"));
        }

        return new EntitlementSummary(base.category(), base.policyVersion(), new ArrayList<>(permissions),
                Map.copyOf(limits), Map.copyOf(pricing), safeOverrides);
    }

    private void addStrings(Set<String> target, Object value) {
        if (value instanceof List<?> values) {
            values.stream().filter(String.class::isInstance).map(String.class::cast)
                    .filter(item -> !item.isBlank()).forEach(target::add);
        }
    }

    private void removeStrings(Set<String> target, Object value) {
        if (value instanceof List<?> values) {
            values.stream().filter(String.class::isInstance).map(String.class::cast).forEach(target::remove);
        }
    }

    private void mergeMap(Map<String, Object> target, Object value) {
        if (value instanceof Map<?, ?> values) {
            values.forEach((key, item) -> {
                if (key instanceof String name && !name.isBlank()
                        && (item == null || item instanceof String || item instanceof Number || item instanceof Boolean)) {
                    target.put(name, item);
                }
            });
        }
    }
}
