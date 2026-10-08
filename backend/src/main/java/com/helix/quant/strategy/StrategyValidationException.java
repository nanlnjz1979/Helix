package com.helix.quant.strategy;

/**
 * 策略入参校验失败时抛出，映射为 HTTP 400。
 */
public class StrategyValidationException extends RuntimeException {
    public StrategyValidationException(String message) {
        super(message);
    }
}
