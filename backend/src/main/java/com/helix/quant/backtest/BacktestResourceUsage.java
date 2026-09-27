package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

public record BacktestResourceUsage(
        String runId,
        String ownerId,
        BigDecimal cpuSeconds,
        Long peakMemoryBytes,
        Long durationMs,
        Long outputBytes,
        String sdkVersion,
        String workerImageDigest,
        OffsetDateTime recordedAt) {

    public static BacktestResourceUsage fromPayload(String ownerId, String runId, Map<String, Object> payload) {
        if (payload == null) return null;
        Object nested = payload.get("resourceUsage");
        if (!(nested instanceof Map<?, ?>)) nested = payload.get("runtime");
        if (!(nested instanceof Map<?, ?>)) nested = payload;
        if (!(nested instanceof Map<?, ?> values)) return null;
        return new BacktestResourceUsage(runId, ownerId,
                decimal(values.get("cpuSeconds")), whole(values.get("peakMemoryBytes")),
                whole(values.get("durationMs")), whole(values.get("outputBytes")),
                text(values.get("sdkVersion")), text(values.get("workerImageDigest")), OffsetDateTime.now());
    }

    public boolean hasValues() {
        return cpuSeconds != null || peakMemoryBytes != null || durationMs != null || outputBytes != null
                || sdkVersion != null || workerImageDigest != null;
    }

    private static BigDecimal decimal(Object value) {
        try {
            if (value == null) return null;
            BigDecimal result = new BigDecimal(value.toString());
            return result.signum() >= 0 ? result : null;
        } catch (RuntimeException ignored) { return null; }
    }

    private static Long whole(Object value) {
        try {
            if (value == null) return null;
            long result = Long.parseLong(value.toString());
            return result >= 0 ? result : null;
        } catch (RuntimeException ignored) { return null; }
    }

    private static String text(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        return value.toString();
    }
}
