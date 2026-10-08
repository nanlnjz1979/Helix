package com.helix.quant.admin;

/** 越权防护：操作针对受保护账号（操作人自身或最后一个管理员），映射为 HTTP 409。 */
public class AdminUserProtectedException extends RuntimeException {
    public AdminUserProtectedException(String message) {
        super(message);
    }
}
