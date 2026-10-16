package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 回测资源用量。
 *
 * <p>记录 CPU 秒数、峰值内存（字节）、耗时（毫秒）、产物字节数及 SDK/镜像版本，供计量与展示。</p>
 */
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

    /**
     * 从回调 payload 兼容提取资源用量：优先 {@code resourceUsage}，其次 {@code runtime}，
     * 最后顶层字段。非负校验，非法或缺失置 null；payload 为 null 时返回 null。
     *
     * <p>SDK 版本键名以 Worker 实际输出为准（{@code qwesdkVersion}）；{@code sdkVersion}
     * 只作历史兼容——结果 runtime 里从来没有过这个键，早先只读它等于恒为 null。
     */
    public static BacktestResourceUsage fromPayload(String ownerId, String runId, Map<String, Object> payload) {
        if (payload == null) return null;
        Object nested = payload.get("resourceUsage");
        if (!(nested instanceof Map<?, ?>)) nested = payload.get("runtime");
        if (!(nested instanceof Map<?, ?>)) nested = payload;
        if (!(nested instanceof Map<?, ?> values)) return null;
        return new BacktestResourceUsage(runId, ownerId,
                decimal(values.get("cpuSeconds")), whole(values.get("peakMemoryBytes")),
                whole(values.get("durationMs")), whole(values.get("outputBytes")),
                text(firstPresent(values, "qwesdkVersion", "sdkVersion")),
                text(values.get("workerImageDigest")), OffsetDateTime.now());
    }

    /** 取第一个存在且非空的键值；两个都空则返回 null。 */
    private static Object firstPresent(Map<?, ?> values, String primary, String fallback) {
        Object value = values.get(primary);
        if (value != null && !value.toString().isBlank()) return value;
        return values.get(fallback);
    }

    /** 是否至少有一个有效字段（用于决定是否落库）。 */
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
