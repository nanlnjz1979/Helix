package com.helix.quant.auth;

/**
 * 登录失败次数超出窗口上限。对外返回 429，提示稍后再试，不透露账号是否存在。
 */
public class TooManyLoginAttemptsException extends RuntimeException {
    public TooManyLoginAttemptsException() {
        super("登录尝试过于频繁，请稍后再试");
    }
}
