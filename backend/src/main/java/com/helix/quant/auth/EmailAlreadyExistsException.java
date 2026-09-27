package com.helix.quant.auth;

public class EmailAlreadyExistsException extends RuntimeException {
    public EmailAlreadyExistsException(String email) {
        super("邮箱已注册: " + email);
    }
}
