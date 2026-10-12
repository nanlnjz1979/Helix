package com.helix.quant.admin;

/** 策略不存在或已被软删除；详情统一按 404 处理，不泄漏资源存在性。 */
public class AdminStrategyNotFoundException extends RuntimeException {
    public AdminStrategyNotFoundException(String message) {
        super(message);
    }
}
