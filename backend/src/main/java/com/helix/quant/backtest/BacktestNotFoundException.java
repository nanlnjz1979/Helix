package com.helix.quant.backtest;

public class BacktestNotFoundException extends RuntimeException {
    public BacktestNotFoundException(String runId) {
        super("回测不存在或无权访问: " + runId);
    }
}
