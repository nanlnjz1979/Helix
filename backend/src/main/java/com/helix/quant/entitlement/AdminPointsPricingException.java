package com.helix.quant.entitlement;

/** 计费规则校验失败（字段缺失、越界或格式非法）时抛出，由 {@code EntitlementExceptionHandler} 映射为 422。 */
public class AdminPointsPricingException extends IllegalArgumentException {
    public AdminPointsPricingException(String message) {
        super(message);
    }
}
