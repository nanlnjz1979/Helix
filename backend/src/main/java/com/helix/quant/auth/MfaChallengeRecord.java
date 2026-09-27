package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record MfaChallengeRecord(String id, String userId, OffsetDateTime expiresAt,
                                 int attemptCount, OffsetDateTime consumedAt,
                                 OffsetDateTime createdAt) {
    public boolean isUsable(OffsetDateTime now) {
        return consumedAt == null && attemptCount < 5 && expiresAt.isAfter(now);
    }
}
