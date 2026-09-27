package com.helix.quant.backtest;

import java.util.List;

public interface BacktestEventRepository {
    boolean insertIfAbsent(BacktestEvent event);

    void upsertSubmissionLog(String runId, String level, String message);

    List<BacktestEvent> findAfterSequence(String runId, long sequence);
}
