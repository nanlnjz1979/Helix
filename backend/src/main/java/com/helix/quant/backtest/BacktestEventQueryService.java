package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回测事件回放查询。
 *
 * <p>用于 SSE 断点续传：返回运行快照与 {@code sequence} 大于 {@code afterSequence} 的事件。</p>
 */
@Service
public class BacktestEventQueryService {
    private final BacktestEventRepository events;
    private final BacktestRunRepository runs;

    public BacktestEventQueryService(BacktestEventRepository events, BacktestRunRepository runs) {
        this.events = events;
        this.runs = runs;
    }

    /**
     * 回放事件。
     *
     * @param afterSequence 起始序号（不含）；-1 表示从头。小于 -1 视为非法
     * @throws BacktestValidationException afterSequence 非法
     * @throws BacktestNotFoundException 回测不存在或不属于该主体
     */
    @Transactional(readOnly = true)
    public BacktestEventReplay replay(String runId, String ownerId, long afterSequence) {
        if (afterSequence < -1) throw new BacktestValidationException("Last-Event-ID 不合法");
        BacktestRunSnapshot snapshot = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        return new BacktestEventReplay(snapshot, events.findAfterSequence(runId, Math.max(-1, afterSequence)));
    }
}
