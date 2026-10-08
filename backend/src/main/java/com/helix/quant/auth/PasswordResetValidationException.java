package com.helix.quant.auth;

/** 密码重置参数校验失败（令牌无效/过期、新口令不合规等）抛出。 */
public class PasswordResetValidationException extends RuntimeException {
    public PasswordResetValidationException(String message) {
        super(message);
    }
}
