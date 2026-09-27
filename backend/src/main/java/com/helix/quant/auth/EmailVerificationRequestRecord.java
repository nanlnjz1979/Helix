package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record EmailVerificationRequestRecord(
        String id,
        String userId,
        String tokenHash,
        OffsetDateTime expiresAt,
        OffsetDateTime usedAt,
        String sourceHash,
        OffsetDateTime createdAt) {
    public boolean isUsable(OffsetDateTime now) {
        return usedAt == null && expiresAt.isAfter(now);
    }
}
