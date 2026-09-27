package com.helix.quant.auth;

public class MfaCodeInvalidException extends RuntimeException {
    public MfaCodeInvalidException() { super("MFA 验证码无效"); }
}
