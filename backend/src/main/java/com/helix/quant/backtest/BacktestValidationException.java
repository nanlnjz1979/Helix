package com.helix.quant.backtest;

/**
 * 回测相关的入参/状态校验失败，统一由异常处理器映射为 400。
 */
public class BacktestValidationException extends RuntimeException {
    public BacktestValidationException(String message) {
        super(message);
    }
}
