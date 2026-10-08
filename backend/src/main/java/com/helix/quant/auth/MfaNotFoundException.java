package com.helix.quant.auth;

/** 用户尚未启用 MFA 时访问 MFA 相关操作（校验、停用等）抛出。 */
public class MfaNotFoundException extends RuntimeException {
    public MfaNotFoundException() { super("MFA 未启用"); }
}
