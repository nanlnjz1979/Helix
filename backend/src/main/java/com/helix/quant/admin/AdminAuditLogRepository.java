package com.helix.quant.admin;

import java.time.OffsetDateTime;

/** 审计日志查询端口。 */
public interface AdminAuditLogRepository {
    /**
     * 按 action/resourceType/时间范围（null 表示该条件不参与过滤）查询，按时间倒序取第 offset 页起 limit 条。
     * total 为符合同样过滤条件的总条数，供调用方算总页数。
     */
    AdminAuditLogPage find(int limit, int offset, String action, String resourceType,
                           OffsetDateTime from, OffsetDateTime to);
}
