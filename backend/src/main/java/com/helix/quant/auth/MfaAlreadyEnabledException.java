package com.helix.quant.auth;

/** 用户已启用 MFA 时再次发起启用流程抛出，避免覆盖既有密钥与恢复码。 */
public class MfaAlreadyEnabledException extends RuntimeException {
    public MfaAlreadyEnabledException() { super("MFA 已启用"); }
}
