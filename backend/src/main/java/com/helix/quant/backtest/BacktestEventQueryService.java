package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BacktestEventQueryService {
    private final BacktestEventRepository events;
    private final BacktestRunRepository runs;

    public BacktestEventQueryService(BacktestEventRepository events, BacktestRunRepository runs) {
        this.events = events;
        this.runs = runs;
    }

    @Transactional(readOnly = true)
    public BacktestEventReplay replay(String runId, String ownerId, long afterSequence) {
        if (afterSequence < -1) throw new BacktestValidationException("Last-Event-ID 不合法");
        BacktestRunSnapshot snapshot = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        return new BacktestEventReplay(snapshot, events.findAfterSequence(runId, Math.max(-1, afterSequence)));
    }
}
