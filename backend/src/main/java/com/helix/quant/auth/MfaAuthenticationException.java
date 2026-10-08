package com.helix.quant.auth;

/** MFA 二次验证失败（挑战过期、状态非法等），用于统一以同一对外文案拒绝，避免泄露失败细节。 */
public class MfaAuthenticationException extends RuntimeException {
    public MfaAuthenticationException() { super("MFA 验证失败"); }
}
