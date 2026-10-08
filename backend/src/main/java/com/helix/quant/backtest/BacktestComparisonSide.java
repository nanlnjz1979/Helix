package com.helix.quant.backtest;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 对比中的单侧：runId + 结果摘要 + 参数 + 环境。构造时对 Map 做保序、不可变拷贝，null 视为空。 */
public record BacktestComparisonSide(
        String runId,
        Map<String, Object> summary,
        Map<String, Object> parameters,
        Map<String, Object> environment) {
    public BacktestComparisonSide {
        summary = copyPreservingNulls(summary);
        parameters = copyPreservingNulls(parameters);
        environment = copyPreservingNulls(environment);
    }

    private static Map<String, Object> copyPreservingNulls(Map<String, Object> source) {
        return source == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
