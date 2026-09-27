package com.helix.quant.backtest;

import java.util.List;
import java.util.Map;

public record BacktestComparison(
        BacktestComparisonSide left,
        BacktestComparisonSide right,
        List<String> comparabilityWarnings,
        Map<String, Object> parameterDiff,
        Map<String, Object> environmentDiff,
        Map<String, Object> series) {
    public BacktestComparison {
        comparabilityWarnings = comparabilityWarnings == null ? List.of() : List.copyOf(comparabilityWarnings);
        parameterDiff = parameterDiff == null ? Map.of() : Map.copyOf(parameterDiff);
        environmentDiff = environmentDiff == null ? Map.of() : Map.copyOf(environmentDiff);
        series = series == null ? Map.of() : Map.copyOf(series);
    }
}
