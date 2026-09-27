package com.helix.quant.admin;

import java.time.OffsetDateTime;

public record AdminUserSummary(
        String id,
        String email,
        String status,
        String role,
        boolean mfaEnabled,
        long activeSessionCount,
        OffsetDateTime createdAt,
        OffsetDateTime lastActiveAt) {
}
