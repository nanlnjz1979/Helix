package com.helix.quant.backtest;

/** 回测不存在或无权访问（越权与不存在统一按 404 处理，不泄露资源存在性）。 */
public class BacktestNotFoundException extends RuntimeException {
    public BacktestNotFoundException(String runId) {
        super("回测不存在或无权访问: " + runId);
    }
}
