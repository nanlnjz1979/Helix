package com.helix.quant.simulator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builders and validators for the shared simulator-day v2 state contract. */
public final class SimulatorParityContract {
    private static final List<String> FROZEN_INPUT_KEYS = List.of(
            "frozenParameters",
            "frozenSymbols",
            "priceWarmupStartDate",
            "benchmark",
            "executionAdjustmentMode",
            "datasetFingerprint",
            "auxiliaryFingerprint");
    private static final Set<String> RESERVED_CONTEXT_KEYS = Set.of(
            "contextStateVersion",
            "declaredStateKeys",
            "requiredIndicatorDays",
            "auxiliaryWarmupDays",
            "stateOwnership",
            "frozenParameters",
            "frozenSymbols",
            "priceWarmupStartDate",
            "benchmark",
            "executionAdjustmentMode",
            "datasetFingerprint",
            "auxiliaryFingerprint");

    private SimulatorParityContract() {
    }

    public static String datasetFingerprint(Map<String, Object> dataset) {
        Object sourceVersion = dataset == null ? null : dataset.get("frozenSourceVersion");
        if (sourceVersion == null && dataset != null) {
            sourceVersion = dataset.get("version");
        }
        return String.join("@",
                text(dataset == null ? null : dataset.get("id")),
                text(sourceVersion),
                text(dataset == null ? null : dataset.get("frozenManifestHash")));
    }

    public static String auxiliaryFingerprint(Map<String, Object> dataset) {
        if (dataset == null || !(dataset.get("auxiliaryComponents") instanceof List<?> components)) {
            return "";
        }
        List<String> projections = new ArrayList<>();
        for (Object raw : components) {
            if (!(raw instanceof Map<?, ?> component)
                    || "financialMetrics".equals(text(component.get("role")))) {
                continue;
            }
            projections.add(String.join("@",
                    text(component.get("role")),
                    text(component.get("id")),
                    text(component.get("version")),
                    text(component.get("manifestHash"))));
        }
        projections.sort(String::compareTo);
        return String.join("|", projections);
    }

    /**
     * 从新的 executionCapabilities 结构读取声明；兼容旧的扁平能力 map。
     *
     * <p>平台托管持仓时，平台自动补一个保留的 positionLedger，策略作者
     * 只需要声明自定义状态（如果有）。</p>
     */
    public static List<Map<String, Object>> capabilitiesDeclarations(Map<String, Object> capabilities) {
        if (capabilities == null || !(capabilities.get("simulation") instanceof Map<?, ?> simulation)) {
            throw invalid("策略版本缺少执行能力声明");
        }
        String ownership = text(simulation.get("stateOwnership"));
        List<Map<String, Object>> declarations = declarationList(simulation.get("declaredStateKeys"));
        if ("platform".equals(ownership)
                && declarations.stream().noneMatch(item -> "positionLedger".equals(item.get("role")))) {
            List<Map<String, Object>> withPlatform = new ArrayList<>(declarations);
            Map<String, Object> platformLedger = new LinkedHashMap<>();
            platformLedger.put("key", "__platform_positions");
            platformLedger.put("role", "positionLedger");
            platformLedger.put("positionsPath", "positions");
            withPlatform.add(platformLedger);
            declarations = List.copyOf(withPlatform);
        }
        Map<String, Object> flat = new LinkedHashMap<>();
        flat.put("strategyStateContractVersion", text(simulation.get("stateContractVersion")));
        flat.put("declaredStateKeys", declarations);
        flat.put("requiredIndicatorDays", simulation.get("requiredIndicatorDays"));
        flat.put("auxiliaryWarmupDays", simulation.get("auxiliaryWarmupDays"));
        flat.put("stateOwnership", ownership);
        return validateDeclarations(flat);
    }

    public static List<Map<String, Object>> validateDeclarations(Map<String, Object> capabilities) {
        if (capabilities == null
                || !"2.0".equals(text(capabilities.get("strategyStateContractVersion")))) {
            throw invalid("策略能力声明缺少 strategyStateContractVersion=2.0");
        }
        if (!(capabilities.get("declaredStateKeys") instanceof List<?> rawDeclarations)
                || rawDeclarations.isEmpty()) {
            throw invalid("declaredStateKeys 必须是非空数组");
        }

        List<Map<String, Object>> declarations = new ArrayList<>();
        int positionLedgers = 0;
        Set<String> keys = new LinkedHashSet<>();
        for (Object raw : rawDeclarations) {
            if (!(raw instanceof Map<?, ?> declaration)) {
                throw invalid("declaredStateKeys 中存在非法声明");
            }
            String key = text(declaration.get("key"));
            String role = text(declaration.get("role"));
            String positionsPath = text(declaration.get("positionsPath"));
            if (key.isBlank() || RESERVED_CONTEXT_KEYS.contains(key)
                    || !("positionLedger".equals(role) || "custom".equals(role))
                    || positionsPath.isBlank() || !keys.add(key)) {
                throw invalid("declaredStateKeys 中存在非法或重复声明");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("key", key);
            normalized.put("role", role);
            normalized.put("positionsPath", positionsPath);
            declarations.add(normalized);
            if ("positionLedger".equals(role)) {
                positionLedgers++;
            }
        }
        if (positionLedgers != 1) {
            throw invalid("strategyStateContractVersion=2.0 必须声明且仅声明一个 positionLedger");
        }
        return List.copyOf(declarations);
    }

    public static int requiredIndicatorDays(Map<String, Object> capabilities) {
        return positiveInteger(capabilities == null ? null : capabilities.get("requiredIndicatorDays"),
                "requiredIndicatorDays");
    }

    public static int auxiliaryWarmupDays(Map<String, Object> capabilities) {
        Object raw = capabilities == null ? null : capabilities.get("auxiliaryWarmupDays");
        return raw == null ? 500 : positiveInteger(raw, "auxiliaryWarmupDays");
    }

    public static Map<String, Object> initialStrategyContext(
            List<Map<String, Object>> declarations,
            int requiredIndicatorDays,
            int auxiliaryWarmupDays,
            Map<String, Object> frozenInputs) {
        return initialStrategyContext(declarations, requiredIndicatorDays, auxiliaryWarmupDays,
                frozenInputs, "strategy");
    }

    public static Map<String, Object> initialStrategyContext(
            List<Map<String, Object>> declarations,
            int requiredIndicatorDays,
            int auxiliaryWarmupDays,
            Map<String, Object> frozenInputs,
            String stateOwnership) {
        if (requiredIndicatorDays < 1 || auxiliaryWarmupDays < 1) {
            throw invalid("requiredIndicatorDays 和 auxiliaryWarmupDays 必须为正整数");
        }
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("contextStateVersion", "2.0");
        context.put("stateOwnership", stateOwnership == null ? "strategy" : stateOwnership);
        context.put("declaredStateKeys", List.copyOf(declarations));
        context.put("requiredIndicatorDays", requiredIndicatorDays);
        context.put("auxiliaryWarmupDays", auxiliaryWarmupDays);
        for (String key : FROZEN_INPUT_KEYS) {
            if (frozenInputs == null || !frozenInputs.containsKey(key)) {
                throw invalid("冻结输入缺少 " + key);
            }
            context.put(key, frozenInputs.get(key));
        }
        for (Map<String, Object> declaration : declarations) {
            String key = String.valueOf(declaration.get("key"));
            if ("positionLedger".equals(declaration.get("role"))) {
                Map<String, Object> state = new LinkedHashMap<>();
                state.put(String.valueOf(declaration.get("positionsPath")), new LinkedHashMap<>());
                context.put(key, state);
            } else {
                context.put(key, null);
            }
        }
        return context;
    }

    private static int positiveInteger(Object value, String field) {
        if (value == null || value instanceof Boolean) {
            throw invalid(field + " 必须为正整数");
        }
        try {
            int parsed = Integer.parseInt(String.valueOf(value).trim());
            if (parsed < 1) {
                throw invalid(field + " 必须为正整数");
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw invalid(field + " 必须为正整数");
        }
    }

    private static List<Map<String, Object>> declarationList(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<Map<String, Object>> declarations = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) continue;
            Map<String, Object> declaration = new LinkedHashMap<>();
            declaration.put("key", text(map.get("key")));
            declaration.put("role", text(map.get("role")));
            declaration.put("positionsPath", text(map.get("positionsPath")));
            declarations.add(declaration);
        }
        return List.copyOf(declarations);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static SimulatorValidationException invalid(String message) {
        return new SimulatorValidationException(message);
    }
}
