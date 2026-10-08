package com.helix.quant.strategy;

/**
 * 策略不存在或当前用户无权访问时抛出。
 *
 * <p>出于越权防护，对"不存在"与"无权限"统一返回同一异常与文案，
 * 避免通过错误信息探测他人策略是否存在。</p>
 */
public class StrategyNotFoundException extends RuntimeException {
    public StrategyNotFoundException(String strategyId) {
        super("策略不存在或无权访问: " + strategyId);
    }
}
