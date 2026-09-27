package com.helix.quant.entitlement;

import java.time.OffsetDateTime;

public record PointsLedgerEntry(
        String id,
        String type,
        String amount,
        String availableDelta,
        String heldDelta,
        OffsetDateTime createdAt) {
}
