package com.helix.quant.auth;

public class MfaAuthenticationException extends RuntimeException {
    public MfaAuthenticationException() { super("MFA 验证失败"); }
}
