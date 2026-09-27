package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record TemplatePointsOperation(
        String id,
        String templateVersionId,
        String status,
        BigDecimal amount,
        String idempotencyKey,
        BigDecimal payerBalance,
        BigDecimal authorBalance,
        OffsetDateTime createdAt) {
}
