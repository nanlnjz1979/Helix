package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Map;

/**
 * 回测运行对外视图。字段与 {@link BacktestRunSnapshot} 对齐，另含目录侧补充的策略名/数据集名、
 * 结果指标（totalReturn/maxDrawdown）、排队位次（queuedAhead）与策略是否已删除（strategyDeleted）等展示字段。
 * 通过 {@code withXxx} 方法在不可变记录上派生新视图。
 */
public record BacktestRunResponse(
        String runId,
        String ownerId,
        String strategyVersionId,
        BacktestRunStatus status,
        int progress,
        String currentStage,
        String idempotencyKey,
        Map<String, Object> requestSnapshot,
        OffsetDateTime createdAt,
        BigDecimal quotedPoints,
        BigDecimal heldPoints,
        int pricingPolicyVersion,
        OffsetDateTime quoteExpiresAt,
        Map<String, Object> pointsBalance,
        String parentRunId,
        int retryNo,
        String errorCode,
        String strategyName,
        Double totalReturn,
        Double maxDrawdown,
        String datasetDisplayName,
        Integer queuedAhead,
        boolean strategyDeleted) {

    public BacktestRunResponse(
            String runId,
            String ownerId,
            String strategyVersionId,
            BacktestRunStatus status,
            int progress,
            String currentStage,
            String idempotencyKey,
            Map<String, Object> requestSnapshot,
            OffsetDateTime createdAt,
            BigDecimal quotedPoints,
            BigDecimal heldPoints,
            int pricingPolicyVersion,
            OffsetDateTime quoteExpiresAt,
            Map<String, Object> pointsBalance,
            String parentRunId,
            int retryNo,
            String errorCode) {
        this(runId, ownerId, strategyVersionId, status, progress, currentStage, idempotencyKey, requestSnapshot,
                createdAt, quotedPoints, heldPoints, pricingPolicyVersion, quoteExpiresAt, pointsBalance,
                parentRunId, retryNo, errorCode, null, null, null, null, null, false);
    }

    public static BacktestRunResponse from(BacktestRunSnapshot snapshot) {
        return from(snapshot, null);
    }

    public static BacktestRunResponse from(BacktestRunSnapshot snapshot, String catalogStrategyName) {
        return from(snapshot, catalogStrategyName, null, null, null);
    }

    public static BacktestRunResponse from(BacktestRunSnapshot snapshot, String catalogStrategyName,
                                            Double totalReturn, Double maxDrawdown) {
        return from(snapshot, catalogStrategyName, null, totalReturn, maxDrawdown);
    }

    public static BacktestRunResponse from(BacktestRunSnapshot snapshot, String catalogStrategyName,
                                            String catalogDatasetName, Double totalReturn, Double maxDrawdown) {
        return from(snapshot, catalogStrategyName, catalogDatasetName, totalReturn, maxDrawdown, false);
    }

    public static BacktestRunResponse from(BacktestRunSnapshot snapshot, String catalogStrategyName,
                                            String catalogDatasetName, Double totalReturn, Double maxDrawdown,
                                            boolean strategyDeleted) {
        return new BacktestRunResponse(
                snapshot.runId(), snapshot.ownerId(), snapshot.strategyVersionId(), snapshot.status(),
                snapshot.progress(), snapshot.currentStage(), snapshot.idempotencyKey(),
                snapshot.requestSnapshot(), snapshot.createdAt(), snapshot.quotedPoints(), snapshot.heldPoints(),
                snapshot.pricingPolicyVersion(), snapshot.quoteExpiresAt(), readPointsBalance(snapshot),
                snapshot.parentRunId(), snapshot.retryNo(), snapshot.errorCode(),
                displayName(snapshot.requestSnapshot(), catalogStrategyName, strategyDeleted), totalReturn, maxDrawdown,
                blankToNull(catalogDatasetName), null, strategyDeleted);
    }

    public BacktestRunResponse withPointsBalance(Map<String, Object> balance) {
        return new BacktestRunResponse(runId, ownerId, strategyVersionId, status, progress, currentStage,
                idempotencyKey, requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, balance == null ? Map.of() : Map.copyOf(balance), parentRunId, retryNo, errorCode,
                strategyName, totalReturn, maxDrawdown, datasetDisplayName, queuedAhead, strategyDeleted);
    }

    public BacktestRunResponse withQueuedAhead(int ahead) {
        return new BacktestRunResponse(runId, ownerId, strategyVersionId, status, progress, currentStage,
                idempotencyKey, requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, pointsBalance, parentRunId, retryNo, errorCode,
                strategyName, totalReturn, maxDrawdown, datasetDisplayName, ahead, strategyDeleted);
    }

    private static String displayName(Map<String, Object> snapshot, String catalogStrategyName,
                                      boolean strategyDeleted) {
        Object frozen = snapshot == null ? null : snapshot.get("strategyName");
        if (frozen instanceof String name && !name.isBlank()) return name;
        if (strategyDeleted) return "已删除策略";
        if (catalogStrategyName != null && !catalogStrategyName.isBlank()) return catalogStrategyName;
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Map<String, Object> readPointsBalance(BacktestRunSnapshot snapshot) {
        Object value = snapshot.requestSnapshot() == null ? null : snapshot.requestSnapshot().get("pointsBalance");
        return value instanceof Map<?, ?> map ? map.entrySet().stream()
                .filter(entry -> entry.getKey() instanceof String)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(entry -> (String) entry.getKey(), Map.Entry::getValue))
                : Map.of();
    }
}
