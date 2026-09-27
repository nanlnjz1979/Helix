package com.helix.quant.entitlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PointsAdminAdjustmentBatch(
        String id,
        String actorId,
        String idempotencyKey,
        String reason,
        int itemCount,
        BigDecimal grantTotal,
        BigDecimal deductTotal,
        OffsetDateTime createdAt,
        boolean replayed) {

    public PointsAdminAdjustmentBatch asReplay() {
        return new PointsAdminAdjustmentBatch(id, actorId, idempotencyKey, reason, itemCount,
                grantTotal, deductTotal, createdAt, true);
    }
}
