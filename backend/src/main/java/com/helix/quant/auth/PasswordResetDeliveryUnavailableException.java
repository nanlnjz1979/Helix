package com.helix.quant.auth;

public class PasswordResetDeliveryUnavailableException extends RuntimeException {
    public PasswordResetDeliveryUnavailableException() {
        super("密码重置投递服务不可用");
    }
}
