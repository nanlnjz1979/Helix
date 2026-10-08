package com.helix.quant.admin;

/** 通用带原因的管理操作请求体（如撤销会话、重置 MFA）。 */
public record AdminActionReasonRequest(String reason) {
}
