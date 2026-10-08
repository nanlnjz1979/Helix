package com.helix.quant.admin;

/** 变更用户状态的请求体：status 取值 active/disabled，reason 用于审计。 */
public record AdminUserStatusRequest(String status, String reason) {
}
