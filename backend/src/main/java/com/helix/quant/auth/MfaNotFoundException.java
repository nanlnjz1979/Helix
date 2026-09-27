package com.helix.quant.auth;

public class MfaNotFoundException extends RuntimeException {
    public MfaNotFoundException() { super("MFA 未启用"); }
}
