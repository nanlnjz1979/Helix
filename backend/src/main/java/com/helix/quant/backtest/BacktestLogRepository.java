package com.helix.quant.backtest;

public interface BacktestLogRepository {
    BacktestLogPage findPage(String runId, String cursor, int limit);
}
