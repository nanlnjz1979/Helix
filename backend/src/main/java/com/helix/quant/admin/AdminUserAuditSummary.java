package com.helix.quant.admin;

import java.time.OffsetDateTime;

/** 用户详情中的单条审计摘要。 */
public record AdminUserAuditSummary(
        String action,
        String outcome,
        OffsetDateTime occurredAt,
        String reason) {
}
