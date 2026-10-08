package com.helix.quant.backtest;

/**
 * 回测重试冲突：仅 FAILED / TIMED_OUT / CANCELLED 等终态可重试，
 * 其他状态（运行中、排队中等）发起重试时抛出，由异常处理器映射为 409。
 */
public class BacktestRetryConflictException extends RuntimeException {
    public BacktestRetryConflictException(String runId, BacktestRunStatus status) {
        super("回测当前状态不可重试: " + runId + " (" + status.name().toLowerCase() + ")");
    }
}
