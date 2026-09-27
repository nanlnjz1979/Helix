package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Map;

public record BacktestRunSnapshot(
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
        String parentRunId,
        int retryNo,
        String errorCode) {

    public BacktestRunSnapshot(String runId, String ownerId, String strategyVersionId,
                               BacktestRunStatus status, int progress, String currentStage,
                               String idempotencyKey, Map<String, Object> requestSnapshot,
                               OffsetDateTime createdAt) {
        this(runId, ownerId, strategyVersionId, status, progress, currentStage, idempotencyKey,
                requestSnapshot, createdAt, BigDecimal.ZERO, BigDecimal.ZERO, 0, null, null, 0, null);
    }

    public BacktestRunSnapshot(String runId, String ownerId, String strategyVersionId,
                               BacktestRunStatus status, int progress, String currentStage,
                               String idempotencyKey, Map<String, Object> requestSnapshot,
                               OffsetDateTime createdAt, BigDecimal quotedPoints,
                               BigDecimal heldPoints, int pricingPolicyVersion,
                               OffsetDateTime quoteExpiresAt) {
        this(runId, ownerId, strategyVersionId, status, progress, currentStage, idempotencyKey,
                requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, null, 0, null);
    }

    public BacktestRunSnapshot(String runId, String ownerId, String strategyVersionId,
                               BacktestRunStatus status, int progress, String currentStage,
                               String idempotencyKey, Map<String, Object> requestSnapshot,
                               OffsetDateTime createdAt, BigDecimal quotedPoints,
                               BigDecimal heldPoints, int pricingPolicyVersion,
                               OffsetDateTime quoteExpiresAt, String parentRunId, int retryNo) {
        this(runId, ownerId, strategyVersionId, status, progress, currentStage, idempotencyKey,
                requestSnapshot, createdAt, quotedPoints, heldPoints, pricingPolicyVersion,
                quoteExpiresAt, parentRunId, retryNo, null);
    }
}
