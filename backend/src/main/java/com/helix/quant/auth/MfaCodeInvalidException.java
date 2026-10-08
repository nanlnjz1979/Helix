package com.helix.quant.auth;

/** TOTP 动态码或恢复码校验不通过时抛出，对外文案统一以免区分「码错误」与「无此用户」。 */
public class MfaCodeInvalidException extends RuntimeException {
    public MfaCodeInvalidException() { super("MFA 验证码无效"); }
}
