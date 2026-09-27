package com.helix.quant.backtest;

import java.util.Optional;

public interface BacktestResultRepository {
    boolean insertIfAbsent(BacktestResult result);
    Optional<BacktestResult> findByRunId(String runId);
}
