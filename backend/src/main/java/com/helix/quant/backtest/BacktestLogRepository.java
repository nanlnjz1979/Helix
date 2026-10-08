package com.helix.quant.backtest;

/** 回测日志仓储：按游标分页读取指定运行的日志。 */
public interface BacktestLogRepository {
    BacktestLogPage findPage(String runId, String cursor, int limit);
}
