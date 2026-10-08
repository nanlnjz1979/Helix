package com.helix.quant.admin;

/** 审计日志查询失败（底层数据访问异常），映射为 HTTP 500。 */
public class AdminAuditLogUnavailableException extends RuntimeException {
    public AdminAuditLogUnavailableException(Throwable cause) {
        super("审计日志暂时不可用", cause);
    }
}
