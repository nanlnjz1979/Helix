package com.helix.quant.backtest;

import java.util.Optional;

public interface BacktestReportRepository {
    Optional<BacktestReport> findByRunId(String runId);

    BacktestReport insert(BacktestReport report);

    BacktestReport update(BacktestReport report);
}
