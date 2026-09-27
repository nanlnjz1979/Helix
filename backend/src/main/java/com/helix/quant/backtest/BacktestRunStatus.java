package com.helix.quant.backtest;

public enum BacktestRunStatus {
    CREATED, SUBMITTING, QUEUED, RUNNING, PERSISTING,
    CANCELLING, SUCCEEDED, CANCELLED, FAILED, TIMED_OUT
}
