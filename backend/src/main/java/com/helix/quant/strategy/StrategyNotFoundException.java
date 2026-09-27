package com.helix.quant.strategy;

public class StrategyNotFoundException extends RuntimeException {
    public StrategyNotFoundException(String strategyId) {
        super("策略不存在或无权访问: " + strategyId);
    }
}
