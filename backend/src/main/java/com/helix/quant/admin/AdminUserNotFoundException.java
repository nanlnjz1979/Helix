package com.helix.quant.admin;

/** 目标用户不存在，映射为 HTTP 404。 */
public class AdminUserNotFoundException extends RuntimeException {
    public AdminUserNotFoundException(String userId) {
        super("用户不存在: " + userId);
    }
}
