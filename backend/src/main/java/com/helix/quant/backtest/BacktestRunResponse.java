package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Map;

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
        Integer queuedAhead) {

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
                parentRunId, retryNo, errorCode, null, null, null, null, null);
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
        return new BacktestRunResponse(
                snapshot.runId(), snapshot.ownerId(), snapshot.strategyVersionId(), snapshot.status(),
                snapshot.progress(), snapshot.currentStage(), snapshot.idempotencyKey(),
                snapshot.requestSnapshot(), snapshot.createdAt(), snapshot.quotedPoints(), snapshot.heldPoints(),
                snapshot.pricingPolicyVersion(), snapshot.quoteExpiresAt(), readPointsBalance(snapshot),
                snapshot.parentRunId(), snapshot.retryNo(), snapshot.errorCode(),
                displayName(snapshot.requestSnapshot(), catalogStrategyName), totalReturn, maxDrawdown,
                blankToNull(catalogDatasetName), null);
    }

    public BacktestRunResponse withPointsBalance(Map<String, Object> balance) {
        return new BacktestRunResponse(runId, ownerId, strategyVersionId, status, progress, currentStage,
                idempotencyKey, requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, balance == null ? Map.of() : Map.copyOf(balance), parentRunId, retryNo, errorCode,
                strategyName, totalReturn, maxDrawdown, datasetDisplayName, queuedAhead);
    }

    public BacktestRunResponse withQueuedAhead(int ahead) {
        return new BacktestRunResponse(runId, ownerId, strategyVersionId, status, progress, currentStage,
                idempotencyKey, requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, pointsBalance, parentRunId, retryNo, errorCode,
                strategyName, totalReturn, maxDrawdown, datasetDisplayName, ahead);
    }

    private static String displayName(Map<String, Object> snapshot, String catalogStrategyName) {
        Object frozen = snapshot == null ? null : snapshot.get("strategyName");
        if (frozen instanceof String name && !name.isBlank()) return name;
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
