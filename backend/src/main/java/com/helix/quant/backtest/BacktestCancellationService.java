package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class BacktestCancellationService {
    private final BacktestRunRepository runs;
    private final OutboxEventRepository outbox;

    public BacktestCancellationService(BacktestRunRepository runs, OutboxEventRepository outbox) {
        this.runs = runs;
        this.outbox = outbox;
    }

    @Transactional
    public BacktestRunResponse cancel(String ownerId, String runId) {
        BacktestRunSnapshot current = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        if (isTerminal(current.status())) throw new BacktestCancellationConflictException(runId, current.status());
        if (current.status() == BacktestRunStatus.CANCELLING) return BacktestRunResponse.from(current);

        if (runs.markCancelling(runId, ownerId)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("runId", runId);
            payload.put("ownerId", ownerId);
            payload.put("requestedAt", OffsetDateTime.now(ZoneOffset.UTC));
            if (outbox != null) {
                outbox.insert(new OutboxEvent("obx_" + runId + "_cancel", "backtest_run", runId,
                        "BACKTEST_CANCEL_REQUESTED", payload, OffsetDateTime.now(ZoneOffset.UTC)));
            }
        }
        BacktestRunSnapshot latest = runs.findById(runId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        if (isTerminal(latest.status())) throw new BacktestCancellationConflictException(runId, latest.status());
        if (latest.status() != BacktestRunStatus.CANCELLING) {
            throw new BacktestCancellationConflictException(runId, latest.status());
        }
        return BacktestRunResponse.from(latest);
    }

    private boolean isTerminal(BacktestRunStatus status) {
        return status == BacktestRunStatus.SUCCEEDED || status == BacktestRunStatus.CANCELLED
                || status == BacktestRunStatus.FAILED || status == BacktestRunStatus.TIMED_OUT;
    }
}
