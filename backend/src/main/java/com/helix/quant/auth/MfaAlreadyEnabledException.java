package com.helix.quant.auth;

public class MfaAlreadyEnabledException extends RuntimeException {
    public MfaAlreadyEnabledException() { super("MFA 已启用"); }
}
