package com.helix.quant.admin;

public class AdminUserNotFoundException extends RuntimeException {
    public AdminUserNotFoundException(String userId) {
        super("用户不存在: " + userId);
    }
}
