package com.helix.quant.admin;

/** 策略管理请求参数不合法（pageSize 越界、状态枚举不支持等）。 */
public class AdminStrategyValidationException extends RuntimeException {
    public AdminStrategyValidationException(String message) {
        super(message);
    }
}
