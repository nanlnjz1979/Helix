package com.helix.quant.backtest;

import java.util.Optional;

/** 回测报告仓储：按 runId 查询/插入/更新（一个回测对应一份报告）。 */
public interface BacktestReportRepository {
    Optional<BacktestReport> findByRunId(String runId);

    BacktestReport insert(BacktestReport report);

    BacktestReport update(BacktestReport report);
}
