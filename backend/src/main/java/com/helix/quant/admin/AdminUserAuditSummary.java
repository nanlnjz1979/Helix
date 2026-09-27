package com.helix.quant.admin;

import java.time.OffsetDateTime;

public record AdminUserAuditSummary(
        String action,
        String outcome,
        OffsetDateTime occurredAt,
        String reason) {
}
