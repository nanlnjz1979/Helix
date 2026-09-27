package com.helix.quant.backtest;

import java.util.Optional;

public interface BacktestRunRepository {
    BacktestRunPage findPage(String ownerId, String status, String cursor, int pageSize);

    Optional<BacktestRunSnapshot> findById(String runId);

    Optional<BacktestRunSnapshot> findByIdempotencyKey(String ownerId, String idempotencyKey);

    Optional<BacktestRunSnapshot> findByIdForOwner(String runId, String ownerId);

    BacktestRunSnapshot insert(BacktestRunSnapshot snapshot);

    void updateStatus(String runId, BacktestRunStatus status, int progress, String currentStage);

    void recordErrorCode(String runId, String errorCode);

    boolean markSubmissionFailed(String runId);

    void markQueued(String runId, ExecutionGatewaySubmission submission);

    default void noteActiveStage(String runId, String stage) {
    }

    boolean markCancelling(String runId, String ownerId);

    boolean markCancelled(String runId);

    default Optional<String> findCeleryTaskId(String runId) {
        return Optional.empty();
    }
}
