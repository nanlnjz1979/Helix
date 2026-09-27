package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record MfaRecord(String userId, String status, String secretCiphertext,
                        OffsetDateTime setupExpiresAt, OffsetDateTime enabledAt,
                        OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    public boolean isPending() { return "pending".equals(status); }
    public boolean isEnabled() { return "enabled".equals(status); }
}
