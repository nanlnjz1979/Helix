package com.helix.quant.backtest;

import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.PointsLedgerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回测无法投递到执行网关时完成收尾清理。
 * 账本与配额操作刻意与运行终态迁移保持在同一事务内。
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

    /**
     * 提交失败兜底：把 created/submitting/cancelling（或已 failed）的运行收敛为 failed 终态，
     * 并在同一事务内释放配额、退还冻结积分。reason 为空时记 submission_failed。
     */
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

    /**
     * 取消收敛：仅当运行可迁移到 cancelled 时，释放配额并退还冻结积分；reason 为空时记 cancelled。
     */
    @Transactional
    public void cancel(String runId, String reason) {
        BacktestRunSnapshot run = runs.findById(runId).orElse(null);
        if (run == null || !runs.markCancelled(runId)) return;

        quotaService.release(run.ownerId(), runId);
        pointsLedger.refund(run.ownerId(), runId,
                reason == null || reason.isBlank() ? "cancelled" : reason);
    }
}
