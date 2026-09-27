package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record SessionRecord(String id, String userId, String refreshTokenHash,
                            OffsetDateTime expiresAt, OffsetDateTime revokedAt, OffsetDateTime createdAt) {
}
