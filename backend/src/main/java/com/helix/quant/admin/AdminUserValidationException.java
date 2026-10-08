package com.helix.quant.admin;

/** 用户管理请求校验失败，映射为 HTTP 400。 */
public class AdminUserValidationException extends RuntimeException {
    public AdminUserValidationException(String message) {
        super(message);
    }
}
