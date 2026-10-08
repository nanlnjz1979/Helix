package com.helix.quant.entitlement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 应用收窄且可审计的覆盖格式，不允许任意替换策略。 */
public final class EffectiveEntitlementCalculator {
    /**
     * 将一组覆盖项依次应用到基础权益上，返回合并后的有效权益（不可变）。
     *
     * <p>覆盖格式刻意收窄以保证可审计：只能对 permissions 做增/删（addPermissions/removePermissions），
     * 对 limits/pricing 做键级合并，无法整体替换策略。合并按 overrides 的给定顺序依次生效（后者覆盖前者），
     * 且仅接受 String/Number/Boolean 或 null 的值，其余类型忽略。</p>
     *
     * @param base      基础权益（通常来自类别当前策略）
     * @param overrides 用户级覆盖项，可为 null
     * @return 合并后的有效权益
     */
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

    /** 从覆盖定义的 addPermissions 中提取非空字符串加入权限集合。 */
    private void addStrings(Set<String> target, Object value) {
        if (value instanceof List<?> values) {
            values.stream().filter(String.class::isInstance).map(String.class::cast)
                    .filter(item -> !item.isBlank()).forEach(target::add);
        }
    }

    /** 从覆盖定义的 removePermissions 中提取字符串并从权限集合移除。 */
    private void removeStrings(Set<String> target, Object value) {
        if (value instanceof List<?> values) {
            values.stream().filter(String.class::isInstance).map(String.class::cast).forEach(target::remove);
        }
    }

    /** 键级合并：仅接受标量值（String/Number/Boolean/null），键名非空才写入。 */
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
