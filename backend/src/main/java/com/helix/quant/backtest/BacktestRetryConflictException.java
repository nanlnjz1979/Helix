package com.helix.quant.backtest;

public class BacktestRetryConflictException extends RuntimeException {
    public BacktestRetryConflictException(String runId, BacktestRunStatus status) {
        super("回测当前状态不可重试: " + runId + " (" + status.name().toLowerCase() + ")");
    }
}
