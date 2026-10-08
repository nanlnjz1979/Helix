package com.helix.quant.backtest;

import java.time.temporal.ChronoUnit;
import java.util.Map;

/** 依据冻结的股票池与日期区间估算有界的回测预算。 */
final class BacktestTimeoutEstimator {
    static final int MIN_SECONDS = 300;
    static final int MAX_SECONDS = 3600;
    private static final int UNKNOWN_SYMBOL_FALLBACK = 5000;
    private static final int STARTUP_ALLOWANCE_SECONDS = 180;
    // 版本化的规划假设，并非对实际吞吐量的承诺。
    private static final int ROWS_PER_MINUTE = 2_500;

    /** 由「股票数 × 交易日数」估算行数，按 ROWS_PER_MINUTE 折算分钟，并夹在 [MIN_SECONDS, MAX_SECONDS] 内。 */
    int estimateSeconds(int symbolCount, int tradingDays) {
        long estimatedRows = (long) Math.max(symbolCount, 1) * Math.max(tradingDays, 1);
        long minutes = (estimatedRows + ROWS_PER_MINUTE - 1) / ROWS_PER_MINUTE;
        return (int) Math.max(MIN_SECONDS,
                Math.min(MAX_SECONDS, STARTUP_ALLOWANCE_SECONDS + minutes * 60));
    }

    /**
     * 由请求（或 Manifest 推断的股票池）与日期区间估算超时预算。
     * 交易日按「自然日 × 5/7」近似（区间为闭区间）；股票池为空时从 Manifest 的行数/交易日反推平均标的数。
     */
    Estimate estimate(CreateBacktestRequest request, Map<String, Object> manifest) {
        int symbolCount = request.symbols() == null || request.symbols().isEmpty()
                ? manifestSymbolEstimate(manifest, request.dataset().adjustmentMode())
                : (int) request.symbols().stream().map(String::trim).distinct().count();
        if (symbolCount <= 0) symbolCount = UNKNOWN_SYMBOL_FALLBACK;
        long calendarDays = ChronoUnit.DAYS.between(request.dateRange().start(), request.dateRange().end()) + 1;
        int tradingDays = (int) Math.max(1, (calendarDays * 5 + 6) / 7);
        int seconds = estimateSeconds(symbolCount, tradingDays);
        return new Estimate(symbolCount, tradingDays, seconds);
    }

    private int manifestSymbolEstimate(Map<String, Object> manifest, String adjustmentMode) {
        if (manifest == null) return UNKNOWN_SYMBOL_FALLBACK;
        int datasetTradingDays = nestedNumber(manifest, "coverage", "tradingDays");
        int rows = 0;
        Object componentsValue = manifest.get("components");
        if (componentsValue instanceof Map<?, ?> components
                && components.get("daily") instanceof Map<?, ?> daily
                && daily.get("tables") instanceof Map<?, ?> tables) {
            Object tableName = tables.get(normalizeAdjustmentMode(adjustmentMode));
            if (tableName != null) rows = nestedNumber(manifest, "rowCounts", tableName.toString());
        }
        // 缺少 Manifest 统计时不得因此缩小自动股票池的预算。
        if (rows <= 0 || datasetTradingDays <= 0) return UNKNOWN_SYMBOL_FALLBACK;
        long averageSymbols = ((long) rows + datasetTradingDays - 1) / datasetTradingDays;
        return (int) Math.min(UNKNOWN_SYMBOL_FALLBACK, Math.max(1, averageSymbols));
    }

    private String normalizeAdjustmentMode(String value) {
        if (value == null) return "";
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "前复权", "qfq" -> "qfq";
            case "后复权", "hfq" -> "hfq";
            case "不复权", "none" -> "none";
            default -> "";
        };
    }

    private int nestedNumber(Map<String, Object> value, String parent, String key) {
        Object nested = value.get(parent);
        if (!(nested instanceof Map<?, ?> map)) return 0;
        Object raw = map.get(key);
        if (!(raw instanceof Number number)) return 0;
        long parsed = number.longValue();
        return parsed <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, parsed);
    }

    /** 估算结果：symbolCount/tradingDays 为估算输入，seconds 为最终超时预算（秒）。 */
    record Estimate(int symbolCount, int tradingDays, int seconds) {
        Map<String, Object> policy() {
            return Map.of(
                    "mode", "server_estimated",
                    "estimateVersion", "v1",
                    "estimatedSeconds", seconds,
                    "hardLimitSeconds", MAX_SECONDS,
                    "symbolCountEstimate", symbolCount,
                    "tradingDaysEstimate", tradingDays,
                    "rowsPerMinuteAssumption", ROWS_PER_MINUTE);
        }
    }
}
