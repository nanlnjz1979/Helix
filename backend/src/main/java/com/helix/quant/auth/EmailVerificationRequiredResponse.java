package com.helix.quant.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 邮箱验证待完成响应（注册或登录命中未验证邮箱时返回，HTTP 202）。
 * status 固定为 "email_verification_required"；同时以 Jackson 属性与 getter 两种形式暴露，
 * 兼顾 record 风格与 JavaBean 序列化；null 字段不序列化。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EmailVerificationRequiredResponse extends AuthSessionResponse {
    private final String status = "email_verification_required";
    private final String email;
    private final String registeredUserId;

    public EmailVerificationRequiredResponse(String email, String userId) {
        super(null, null, null, (Long) null, null);
        this.email = email;
        this.registeredUserId = userId;
    }

    public String status() { return status; }
    public String email() { return email; }
    public String userId() { return registeredUserId; }
    public String getStatus() { return status; }
    public String getEmail() { return email; }
    public String getUserId() { return registeredUserId; }
}
