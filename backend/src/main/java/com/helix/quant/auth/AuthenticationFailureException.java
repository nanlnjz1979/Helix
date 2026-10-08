package com.helix.quant.auth;

/** 认证失败（口令错误、令牌无效、账号不可用等）统一抛出；对外文案不区分具体原因以防枚举账号。 */
public class AuthenticationFailureException extends RuntimeException {
    public AuthenticationFailureException(String message) {
        super(message);
    }
}
