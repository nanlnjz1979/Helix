package com.helix.quant.capability;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 策略执行能力：把「可回测」和「可模拟」拆成策略版本的显式元数据。
 *
 * <p>背景：回测是一次性连续执行，模拟盘是逐日推进。策略若没有声明跨日状态，
 * 模拟盘第二天无法恢复持仓/冷却期，平台会 fail-closed。把能力声明塞进用户面
 * 的 parameterSchema 会让作者误以为「回测能跑就能模拟」，因此这里把能力提升为
 * 独立对象，并由模拟会话入口统一读取。</p>
 *
 * <p>兼容：旧快照没有 executionCapabilities 时，仍从 parameterSchema 里的
 * strategyStateContractVersion=2.0 推导；未声明的旧版本一律标记为不可模拟。</p>
 */
public final class ExecutionCapabilities {
    public static final String SCHEMA_VERSION = "1.0";
    public static final String STATE_CONTRACT_VERSION = "2.0";
    public static final String PLATFORM_LEDGER_KEY = "__platform_positions";
    public static final String PLATFORM_POSITIONS_PATH = "positions";

    public static final String OWNERSHIP_PLATFORM = "platform";
    public static final String OWNERSHIP_STRATEGY = "strategy";
    public static final String OWNERSHIP_NONE = "none";

    private static final Set<String> OWNERSHIPS =
            Set.of(OWNERSHIP_PLATFORM, OWNERSHIP_STRATEGY, OWNERSHIP_NONE);

    private ExecutionCapabilities() {
    }

    /** 模拟资格：supported=false 时 blockers 必须非空，供 UI/API 直接展示。 */
    public record Eligibility(boolean supported, String stateOwnership,
                              List<Map<String, Object>> blockers) {
        public Eligibility {
            stateOwnership = stateOwnership == null ? OWNERSHIP_NONE : stateOwnership;
            blockers = blockers == null ? List.of() : List.copyOf(blockers);
        }
    }

    /**
     * 从策略版本参数 schema 派生能力元数据。
     *
     * <p>只有显式声明 2.0 的版本才标记可模拟；未声明版本仍然可以回测，但
     * simulation.supported=false，并给出可读阻断项。平台托管台账只负责持仓，
     * 不会猜测策略自定义状态。</p>
     */
    public static Map<String, Object> derive(Map<String, Object> parameterSchema,
                                             String code,
                                             String entryPoint) {
        Map<String, Object> schema = parameterSchema == null ? Map.of() : parameterSchema;
        boolean contractDeclared = STATE_CONTRACT_VERSION.equals(
                text(schema.get("strategyStateContractVersion")));
        String ownership = contractDeclared
                ? normalizeOwnership(text(schema.get("stateOwnership")), OWNERSHIP_STRATEGY)
                : OWNERSHIP_NONE;
        List<Map<String, Object>> declarations = contractDeclared
                ? declarations(schema.get("declaredStateKeys"))
                : List.of();
        if (contractDeclared && OWNERSHIP_PLATFORM.equals(ownership)
                && declarations.stream().noneMatch(item -> "positionLedger".equals(item.get("role")))) {
            declarations = withPlatformLedger(declarations);
        }
        int requiredIndicatorDays = positiveInt(schema.get("requiredIndicatorDays"), 0);
        int auxiliaryWarmupDays = positiveInt(schema.get("auxiliaryWarmupDays"), 500);

        List<Map<String, Object>> blockers = new ArrayList<>();
        if (!contractDeclared) {
            blockers.add(blocker("STATE_CONTRACT_MISSING",
                    "策略版本未声明 strategyStateContractVersion=2.0，无法在模拟盘逐日恢复状态"));
        } else {
            if (requiredIndicatorDays < 1) {
                blockers.add(blocker("REQUIRED_INDICATOR_DAYS_MISSING",
                        "策略能力声明缺少有效的 requiredIndicatorDays"));
            }
            long ledgers = declarations.stream()
                    .filter(item -> "positionLedger".equals(item.get("role"))).count();
            if (ledgers != 1) {
                blockers.add(blocker("POSITION_LEDGER_INVALID",
                        "必须声明且仅声明一个 positionLedger"));
            }
        }
        // Phase 3 静态探针：批量预计算整段计划的策略在逐日入口没有可执行计划。
        // 无论是否声明 2.0 都要跑：否则用户先看到「缺声明」，补完声明又冒出第二个
        // 阻断项，来回折腾两轮才知道这个策略根本不适合逐日推进。
        if (looksLikeBatchPlan(code, entryPoint)) {
            blockers.add(blocker("SIMULATION_REQUIRES_DAILY_STEP",
                    "策略在 main(runtime) 中预计算整段交易计划，无法按单个交易日推进；需要改为逐日生成信号"));
        }

        Map<String, Object> simulation = new LinkedHashMap<>();
        simulation.put("supported", blockers.isEmpty());
        simulation.put("stateContractVersion", contractDeclared ? STATE_CONTRACT_VERSION : null);
        simulation.put("stateOwnership", ownership);
        simulation.put("declaredStateKeys", declarations);
        simulation.put("requiredIndicatorDays", requiredIndicatorDays);
        simulation.put("auxiliaryWarmupDays", auxiliaryWarmupDays);
        simulation.put("blockers", blockers);

        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("schemaVersion", SCHEMA_VERSION);
        capabilities.put("simulation", simulation);
        return capabilities;
    }

    /**
     * 读取冻结能力；旧回测没有 executionCapabilities 时从 parameterSchema 回退。
     * 返回值始终是完整的新结构，调用方不需要再兼容两套字段。
     */
    public static Map<String, Object> normalize(Map<String, Object> frozenCapabilities,
                                                Map<String, Object> legacyParameterSchema,
                                                String code,
                                                String entryPoint) {
        Map<String, Object> normalized = frozenCapabilities != null
                && frozenCapabilities.get("simulation") instanceof Map<?, ?>
                ? normalizeShape(frozenCapabilities)
                : derive(legacyParameterSchema, code, entryPoint);
        // 静态探针在读取时也跑一次：SQL 批量回填的历史能力没有代码上下文，
        // 不能因为旧元数据写了 supported=true 就漏掉批量预计算策略。
        if (Boolean.TRUE.equals(((Map<?, ?>) normalized.get("simulation")).get("supported"))
                && looksLikeBatchPlan(code, entryPoint)) {
            Map<String, Object> simulation =
                    new LinkedHashMap<>((Map<String, Object>) normalized.get("simulation"));
            List<Map<String, Object>> blockers =
                    new ArrayList<>(maps(simulation.get("blockers")));
            boolean present = blockers.stream()
                    .anyMatch(item -> "SIMULATION_REQUIRES_DAILY_STEP".equals(item.get("code")));
            if (!present) {
                blockers.add(blocker("SIMULATION_REQUIRES_DAILY_STEP",
                        "策略在 main(runtime) 中预计算整段交易计划，无法按单个交易日推进；需要改为逐日生成信号"));
            }
            simulation.put("supported", false);
            simulation.put("blockers", List.copyOf(blockers));
            normalized.put("simulation", simulation);
        }
        return normalized;
    }

    public static Eligibility eligibility(Map<String, Object> capabilities) {
        Map<?, ?> simulation = capabilities == null ? null
                : capabilities.get("simulation") instanceof Map<?, ?> map ? map : null;
        if (simulation == null) {
            return new Eligibility(false, OWNERSHIP_NONE,
                    List.of(blocker("CAPABILITY_MISSING", "策略版本缺少执行能力声明")));
        }
        boolean supported = Boolean.TRUE.equals(simulation.get("supported"));
        String ownership = normalizeOwnership(text(simulation.get("stateOwnership")), OWNERSHIP_NONE);
        List<Map<String, Object>> blockers = maps(simulation.get("blockers"));
        if (!supported && blockers.isEmpty()) {
            blockers = List.of(blocker("SIMULATION_UNSUPPORTED", "策略版本不支持模拟盘"));
        }
        return new Eligibility(supported, ownership, blockers);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> declarations(Map<String, Object> capabilities) {
        Map<?, ?> simulation = capabilities == null ? null
                : capabilities.get("simulation") instanceof Map<?, ?> map ? map : null;
        return simulation == null ? List.of() : declarations(simulation.get("declaredStateKeys"));
    }

    public static int requiredIndicatorDays(Map<String, Object> capabilities) {
        Map<?, ?> simulation = simulation(capabilities);
        return positiveInt(simulation == null ? null : simulation.get("requiredIndicatorDays"), 0);
    }

    public static int auxiliaryWarmupDays(Map<String, Object> capabilities) {
        Map<?, ?> simulation = simulation(capabilities);
        return positiveInt(simulation == null ? null : simulation.get("auxiliaryWarmupDays"), 500);
    }

    public static String stateOwnership(Map<String, Object> capabilities) {
        Map<?, ?> simulation = simulation(capabilities);
        return normalizeOwnership(text(simulation == null ? null : simulation.get("stateOwnership")),
                OWNERSHIP_NONE);
    }

    /** 平台托管台账声明；key 使用保留名，避免和策略自定义状态冲突。 */
    public static Map<String, Object> platformLedgerDeclaration() {
        Map<String, Object> declaration = new LinkedHashMap<>();
        declaration.put("key", PLATFORM_LEDGER_KEY);
        declaration.put("role", "positionLedger");
        declaration.put("positionsPath", PLATFORM_POSITIONS_PATH);
        return declaration;
    }

    public static Map<String, Object> blocker(String code, String message) {
        Map<String, Object> blocker = new LinkedHashMap<>();
        blocker.put("code", code);
        blocker.put("message", message);
        return blocker;
    }

    private static Map<String, Object> normalizeShape(Map<String, Object> capabilities) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("schemaVersion", text(capabilities.get("schemaVersion")).isBlank()
                ? SCHEMA_VERSION : text(capabilities.get("schemaVersion")));
        Map<?, ?> simulation = (Map<?, ?>) capabilities.get("simulation");
        Map<String, Object> normalizedSimulation = new LinkedHashMap<>();
        boolean supported = Boolean.TRUE.equals(simulation.get("supported"));
        String ownership = normalizeOwnership(text(simulation.get("stateOwnership")), OWNERSHIP_NONE);
        List<Map<String, Object>> declarations =
                declarations(simulation.get("declaredStateKeys"));
        if (OWNERSHIP_PLATFORM.equals(ownership)
                && declarations.stream().noneMatch(item -> "positionLedger".equals(item.get("role")))) {
            declarations = withPlatformLedger(declarations);
        }
        int requiredIndicatorDays = positiveInt(simulation.get("requiredIndicatorDays"), 0);
        int auxiliaryWarmupDays = positiveInt(simulation.get("auxiliaryWarmupDays"), 500);
        List<Map<String, Object>> blockers = new ArrayList<>(maps(simulation.get("blockers")));
        if (supported && !STATE_CONTRACT_VERSION.equals(
                text(simulation.get("stateContractVersion")))) {
            supported = false;
            blockers.add(blocker("STATE_CONTRACT_MISSING",
                    "策略版本未声明 strategyStateContractVersion=2.0"));
        }
        if (supported && requiredIndicatorDays < 1) {
            supported = false;
            blockers.add(blocker("REQUIRED_INDICATOR_DAYS_MISSING",
                    "策略能力声明缺少有效的 requiredIndicatorDays"));
        }
        if (supported && declarations.stream()
                .filter(item -> "positionLedger".equals(item.get("role"))).count() != 1) {
            supported = false;
            blockers.add(blocker("POSITION_LEDGER_INVALID",
                    "必须声明且仅声明一个 positionLedger"));
        }
        normalizedSimulation.put("supported", supported);
        normalizedSimulation.put("stateContractVersion",
                text(simulation.get("stateContractVersion")).isBlank()
                        ? null : text(simulation.get("stateContractVersion")));
        normalizedSimulation.put("stateOwnership", ownership);
        normalizedSimulation.put("declaredStateKeys", declarations);
        normalizedSimulation.put("requiredIndicatorDays", requiredIndicatorDays);
        normalizedSimulation.put("auxiliaryWarmupDays", auxiliaryWarmupDays);
        normalizedSimulation.put("blockers", List.copyOf(blockers));
        normalized.put("simulation", normalizedSimulation);
        return normalized;
    }

    private static Map<?, ?> simulation(Map<String, Object> capabilities) {
        if (capabilities == null) return null;
        return capabilities.get("simulation") instanceof Map<?, ?> map ? map : null;
    }

    private static List<Map<String, Object>> maps(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) continue;
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, value) -> copy.put(String.valueOf(key), value));
            result.add(copy);
        }
        return List.copyOf(result);
    }

    private static List<Map<String, Object>> declarations(Object raw) {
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

    private static List<Map<String, Object>> withPlatformLedger(List<Map<String, Object>> declarations) {
        List<Map<String, Object>> result = new ArrayList<>(declarations);
        result.add(platformLedgerDeclaration());
        return List.copyOf(result);
    }

    private static String normalizeOwnership(String value, String fallback) {
        return OWNERSHIPS.contains(value) ? value : fallback;
    }

    private static int positiveInt(Object value, int fallback) {
        if (value == null || value instanceof Boolean) return fallback;
        try {
            int parsed = Integer.parseInt(String.valueOf(value).trim());
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    /**
     * 识别「在 main 里预计算整段计划」这一无法逐日推进的常见写法。
     *
     * <p>这是静态探针，不是替代真实逐日回放：只针对脚本式入口中同时出现
     * build_plan、runtime.start_date 与 runtime.end_date 的模式。命中后
     * 仍然创建能力元数据，但标记为不可模拟，避免平台托管台账后产生
     * 「会话能建、每天不交易」的假兼容。</p>
     */
    static boolean looksLikeBatchPlan(String code, String entryPoint) {
        if (code == null || code.isBlank() || !isScriptEntry(entryPoint)) return false;
        return code.contains("def build_plan(")
                && code.contains("runtime.start_date")
                && code.contains("runtime.end_date");
    }

    private static boolean isScriptEntry(String entryPoint) {
        if (entryPoint == null) return false;
        return switch (entryPoint) {
            case "qwesdk_script", "qwesdk_script_v1", "qwesdk_script_v2" -> true;
            default -> false;
        };
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
