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
        String errorCode) {

    public static BacktestRunResponse from(BacktestRunSnapshot snapshot) {
        return new BacktestRunResponse(
                snapshot.runId(), snapshot.ownerId(), snapshot.strategyVersionId(), snapshot.status(),
                snapshot.progress(), snapshot.currentStage(), snapshot.idempotencyKey(),
                snapshot.requestSnapshot(), snapshot.createdAt(), snapshot.quotedPoints(), snapshot.heldPoints(),
                snapshot.pricingPolicyVersion(), snapshot.quoteExpiresAt(), readPointsBalance(snapshot),
                snapshot.parentRunId(), snapshot.retryNo(), snapshot.errorCode());
    }

    public BacktestRunResponse withPointsBalance(Map<String, Object> balance) {
        return new BacktestRunResponse(runId, ownerId, strategyVersionId, status, progress, currentStage,
                idempotencyKey, requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, balance == null ? Map.of() : Map.copyOf(balance), parentRunId, retryNo, errorCode);
    }

    private static Map<String, Object> readPointsBalance(BacktestRunSnapshot snapshot) {
        Object value = snapshot.requestSnapshot() == null ? null : snapshot.requestSnapshot().get("pointsBalance");
        return value instanceof Map<?, ?> map ? map.entrySet().stream()
                .filter(entry -> entry.getKey() instanceof String)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(entry -> (String) entry.getKey(), Map.Entry::getValue))
                : Map.of();
    }
}
