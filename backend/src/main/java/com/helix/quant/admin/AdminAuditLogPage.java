package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public record AdminAuditLogPage(
        OffsetDateTime generatedAt,
        long total,
        List<Item> items) {

    public AdminAuditLogPage {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public record Item(
            String id,
            OffsetDateTime occurredAt,
            String actorId,
            String action,
            String resourceType,
            String resourceId,
            String reason,
            String outcome,
            String traceId,
            String beforeSummary,
            String afterSummary) { }
}
