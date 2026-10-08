package com.helix.quant.backtest;

/** 回测处于不可取消状态（已终态或已脱离取消流程）时抛出，映射为 HTTP 冲突。 */
public class BacktestCancellationConflictException extends RuntimeException {
    public BacktestCancellationConflictException(String runId, BacktestRunStatus status) {
        super("回测当前状态不可取消: " + runId + " (" + status.name().toLowerCase() + ")");
    }
}
