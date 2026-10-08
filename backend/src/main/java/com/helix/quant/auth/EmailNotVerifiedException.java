package com.helix.quant.auth;

/** 登录时账号邮箱尚未验证抛出，用于引导用户先完成验证流程。 */
public class EmailNotVerifiedException extends RuntimeException {
    public EmailNotVerifiedException() {
        super("请先完成邮箱验证");
    }
}
