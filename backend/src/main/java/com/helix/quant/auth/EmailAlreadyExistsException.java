package com.helix.quant.auth;

/** 注册时邮箱已被占用抛出。异常消息含邮箱，仅用于服务端日志，对外响应须避免回显以防枚举。 */
public class EmailAlreadyExistsException extends RuntimeException {
    public EmailAlreadyExistsException(String email) {
        super("邮箱已注册: " + email);
    }
}
