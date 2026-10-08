package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Map;

/**
 * 回测运行的持久化快照，对应 {@code backtest_runs} 一行。
 *
 * <p>requestSnapshot 冻结发起时的请求与目录信息（策略源码/参数 Schema/数据集 manifest 等），
 * 重试时据此重建请求。quotedPoints/heldPoints 为报价积分与冻结积分（BigDecimal，金额精度），
 * pricingPolicyVersion 标识计价口径版本，quoteExpiresAt 为报价有效期。
 * parentRunId/retryNo 记录重试来源。
 */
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
