package com.helix.quant.admin;

public class AdminAuditLogUnavailableException extends RuntimeException {
    public AdminAuditLogUnavailableException(Throwable cause) {
        super("审计日志暂时不可用", cause);
    }
}
