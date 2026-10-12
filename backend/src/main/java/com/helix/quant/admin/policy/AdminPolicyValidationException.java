package com.helix.quant.admin.policy;

/** 策略取值不合法（缺失、非正数、超长等），映射为 HTTP 400。 */
public class AdminPolicyValidationException extends RuntimeException {
    public AdminPolicyValidationException(String message) {
        super(message);
    }
}
