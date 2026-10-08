package com.helix.quant.admin;

/** 审计日志查询端口。 */
public interface AdminAuditLogRepository {
    /** 按 action/resourceType（null 表示不过滤）查询，最多返回 limit 条，按时间倒序。 */
    AdminAuditLogPage find(int limit, String action, String resourceType);
}
