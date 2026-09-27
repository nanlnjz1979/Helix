package com.helix.quant.backtest;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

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
