package com.helix.quant.admin;

/** 管理员发起密码重置的请求体：reason 用于审计。 */
public record AdminPasswordResetRequest(String reason) {
}
