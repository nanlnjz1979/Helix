package com.helix.quant.backtest;

public class BacktestCancellationConflictException extends RuntimeException {
    public BacktestCancellationConflictException(String runId, BacktestRunStatus status) {
        super("回测当前状态不可取消: " + runId + " (" + status.name().toLowerCase() + ")");
    }
}
