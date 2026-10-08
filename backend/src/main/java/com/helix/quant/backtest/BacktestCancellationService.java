package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 回测取消服务。
 *
 * <p>取消是异步的：{@link #cancel} 仅把运行标记为 CANCELLING 并投递
 * {@code BACKTEST_CANCEL_REQUESTED} outbox 事件，由执行侧停止 Celery 任务后再回调终态。</p>
 *
 * <p>幂等/竞态：重复取消同一 run 直接返回当前快照；标记成功后重新读取状态，
 * 若在并发下已被推进到终态或脱离 CANCELLING，则抛
 * {@link BacktestCancellationConflictException}。终态（SUCCEEDED/CANCELLED/FAILED/TIMED_OUT）
 * 不可取消。</p>
 */
@Service
public class BacktestCancellationService {
    private final BacktestRunRepository runs;
    private final OutboxEventRepository outbox;

    public BacktestCancellationService(BacktestRunRepository runs, OutboxEventRepository outbox) {
        this.runs = runs;
        this.outbox = outbox;
    }

    /**
     * 请求取消回测（幂等）。同一事务内完成状态标记与 outbox 写入。
     *
     * @param ownerId 归属校验主体，非本人或不存在按 404 处理
     * @return 取消中（CANCELLING）的回测快照
     * @throws BacktestCancellationConflictException 已终态或竞态下状态不符
     */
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
