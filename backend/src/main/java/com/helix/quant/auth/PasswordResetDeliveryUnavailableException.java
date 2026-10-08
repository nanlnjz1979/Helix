package com.helix.quant.auth;

/** 密码重置投递通道未配置或不可用时抛出；此时应拒绝请求而非静默成功，避免用户以为已发信。 */
public class PasswordResetDeliveryUnavailableException extends RuntimeException {
    public PasswordResetDeliveryUnavailableException() {
        super("密码重置投递服务不可用");
    }
}
