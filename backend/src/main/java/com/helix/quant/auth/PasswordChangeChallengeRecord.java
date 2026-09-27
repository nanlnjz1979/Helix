package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record PasswordChangeChallengeRecord(String id, String userId,
                                            OffsetDateTime expiresAt,
                                            OffsetDateTime consumedAt,
                                            OffsetDateTime createdAt) {
    public boolean isUsable(OffsetDateTime now) {
        return consumedAt == null && expiresAt.isAfter(now);
    }
}
