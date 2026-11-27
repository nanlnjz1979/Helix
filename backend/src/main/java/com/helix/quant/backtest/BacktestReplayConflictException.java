package com.helix.quant.backtest;

/** A run cannot be replayed as-is because its state or original submission event is unavailable. */
public class BacktestReplayConflictException extends RuntimeException {
    public BacktestReplayConflictException(String runId, BacktestRunStatus status) {
        this(runId, "当前状态不可重放: " + status.name().toLowerCase());
    }

    public BacktestReplayConflictException(String runId, String reason) {
        super("回测不可重放: " + runId + " (" + reason + ")");
    }
}
