package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PointsSettlement(
        String runId,
        String accountId,
        String status,
        BigDecimal quotedPoints,
        BigDecimal actualPoints,
        BigDecimal releasedPoints,
        BigDecimal refundedPoints,
        String reason,
        String idempotencyKey,
        BigDecimal availableBalance,
        BigDecimal heldBalance,
        OffsetDateTime createdAt) {
}
