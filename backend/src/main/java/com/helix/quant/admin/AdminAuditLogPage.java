package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/** 审计日志分页结果：total 为符合过滤条件的总条数，items 为不可变副本。 */
public record AdminAuditLogPage(
        OffsetDateTime generatedAt,
        long total,
        List<Item> items) {

    public AdminAuditLogPage {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** 单条审计记录；actorName 为操作者的可读名（用户已删除时为 null）。 */
    public record Item(
            String id,
            OffsetDateTime occurredAt,
            String actorId,
            String actorName,
            String action,
            String resourceType,
            String resourceId,
            String reason,
            String outcome,
            String traceId,
            String beforeSummary,
            String afterSummary) { }
}
