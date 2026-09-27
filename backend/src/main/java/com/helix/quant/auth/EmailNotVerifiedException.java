package com.helix.quant.auth;

public class EmailNotVerifiedException extends RuntimeException {
    public EmailNotVerifiedException() {
        super("请先完成邮箱验证");
    }
}
