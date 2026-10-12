package com.helix.quant.auth;

/**
 * 用户自助改密请求。
 *
 * @param currentPassword 当前登录口令，用于确认操作人身份
 * @param newPassword 新口令；强度要求与注册一致（8–128 位）
 */
public record ChangePasswordRequest(String currentPassword, String newPassword) {
}
