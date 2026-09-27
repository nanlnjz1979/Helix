package com.helix.quant.backtest;

import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.PointsLedgerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Completes cleanup when a backtest cannot be delivered to the execution gateway.
 * The ledger and quota operations are intentionally kept in the same transaction
 * as the terminal run transition.
 */
@Service
public class BacktestSubmissionFailureService {
    private final BacktestRunRepository runs;
    private final BacktestQuotaService quotaService;
    private final PointsLedgerRepository pointsLedger;

    public BacktestSubmissionFailureService(BacktestRunRepository runs,
                                            BacktestQuotaService quotaService,
                                            PointsLedgerRepository pointsLedger) {
        this.runs = runs;
        this.quotaService = quotaService;
        this.pointsLedger = pointsLedger;
    }

    @Transactional
    public void fail(String runId, String reason) {
        BacktestRunSnapshot run = runs.findById(runId).orElse(null);
        if (run == null) return;

        boolean cleanupRequired = switch (run.status()) {
            case CREATED, SUBMITTING, CANCELLING -> runs.markSubmissionFailed(runId);
            case FAILED -> true;
            default -> false;
        };
        if (!cleanupRequired) return;

        quotaService.release(run.ownerId(), runId);
        pointsLedger.refund(run.ownerId(), runId,
                reason == null || reason.isBlank() ? "submission_failed" : reason);
    }

    @Transactional
    public void cancel(String runId, String reason) {
        BacktestRunSnapshot run = runs.findById(runId).orElse(null);
        if (run == null || !runs.markCancelled(runId)) return;

        quotaService.release(run.ownerId(), runId);
        pointsLedger.refund(run.ownerId(), runId,
                reason == null || reason.isBlank() ? "cancelled" : reason);
    }
}
