package com.helix.quant.factor;

import java.util.LinkedHashMap;
import java.util.Map;

/** 依据冻结的研究负载估算有界的服务端执行预算。 */
public final class FactorResearchTimeoutEstimator {
    // 估算区间下限/上限（秒），估算值会被夹到该区间内。
    public static final int MIN_SECONDS = 300;
    public static final int MAX_SECONDS = 3600;
    // 估算公式版本号，随公式调整递增，便于区分历史估算口径。
    private static final String VERSION = "v1";
    private static final String WALK_FORWARD_VERSION = "v2";
    // 安全系数：在估算值基础上留出的余量（仅作为策略元数据下发给执行侧，不直接参与夹取）。
    private static final double SAFETY_MULTIPLIER = 1.3d;

    /**
     * 依据冻结的研究负载估算有界的执行预算（秒）：基数 + 标的数/交易日/因子数/回看窗口的分档增量，
     * 组合回测额外加成，最后夹在 [{@link #MIN_SECONDS}, {@link #MAX_SECONDS}] 内。
     */
    public Estimate estimate(Workload workload) {
        if (workload == null) throw new IllegalArgumentException("研究负载不能为空");
        int estimate = 180
                + ceilUnits(workload.symbolCount(), 500) * 60
                + ceilUnits(workload.tradingDays(), 250) * 120
                + Math.max(workload.factorCount(), 0) * 30
                + ceilUnits(workload.lookbackDays(), 60) * 30;
        if ("portfolio_backtest".equals(workload.analysisType())) estimate += 120;
        boolean walkForward = workload.walkForwardWindows() > 0;
        if (walkForward) {
            int candidateCount = Math.max(1, workload.candidateCount());
            int validationDayUnits = Math.max(1, ceilUnits(workload.walkForwardDays(), 250));
            estimate += workload.walkForwardWindows() * candidateCount * validationDayUnits * 20;
        }
        estimate = Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, estimate));
        return new Estimate(estimate, MAX_SECONDS, walkForward ? WALK_FORWARD_VERSION : VERSION, SAFETY_MULTIPLIER);
    }

    /** 递归扫描表达式树，取所有 window 参数中的最大值（用于折算回看窗口大小）。 */
    public static int maxWindow(Object expression) {
        if (expression instanceof Map<?, ?> map) {
            int nested = map.values().stream().mapToInt(FactorResearchTimeoutEstimator::maxWindow).max().orElse(0);
            Object rawWindow = map.get("window");
            int own = rawWindow instanceof Number number ? number.intValue() : 0;
            return Math.max(own, nested);
        }
        if (expression instanceof Iterable<?> values) {
            int max = 0;
            for (Object value : values) max = Math.max(max, maxWindow(value));
            return max;
        }
        return 0;
    }

    /**
     * 冻结的研究负载：标的数、交易日数、因子数、回看天数、任务类型，以及可选的
     * Walk-forward 窗口数、候选参数组合数和验证期交易日数。旧调用方的五参数构造器保持 v1 口径。
     */
    public record Workload(int symbolCount, int tradingDays, int factorCount, int lookbackDays,
                           String analysisType, int walkForwardWindows, int candidateCount,
                           int walkForwardDays) {
        public Workload(int symbolCount, int tradingDays, int factorCount, int lookbackDays,
                        String analysisType) {
            this(symbolCount, tradingDays, factorCount, lookbackDays, analysisType, 0, 0, 0);
        }

        public Workload {
            if (symbolCount < 0 || tradingDays < 0 || factorCount < 0 || lookbackDays < 0
                    || walkForwardWindows < 0 || candidateCount < 0 || walkForwardDays < 0) {
                throw new IllegalArgumentException("研究负载参数不能为负数");
            }
        }
    }

    /** 估算结果：估算秒数、硬上限秒数、估算公式版本与安全系数；{@link #asPolicy()} 输出为契约的 timeoutPolicy。 */
    public record Estimate(int estimatedSeconds, int hardLimitSeconds, String estimateVersion,
                           double safetyMultiplier) {
        public Map<String, Object> asPolicy() {
            Map<String, Object> policy = new LinkedHashMap<>();
            policy.put("mode", "server_estimated");
            policy.put("estimateVersion", estimateVersion);
            policy.put("estimatedSeconds", estimatedSeconds);
            policy.put("hardLimitSeconds", hardLimitSeconds);
            policy.put("safetyMultiplier", safetyMultiplier);
            return policy;
        }
    }

    // 向上取整的分档：value 每满一个 unit 计一档，非正数计 0 档。
    private static int ceilUnits(int value, int unit) {
        return value <= 0 ? 0 : (value + unit - 1) / unit;
    }
}
