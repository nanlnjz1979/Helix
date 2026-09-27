package com.helix.quant.entitlement;

import java.math.BigDecimal;

public record PointsHold(
        String accountId,
        String runId,
        BigDecimal amount,
        BigDecimal availableBalance,
        BigDecimal heldBalance,
        String idempotencyKey) {
}
