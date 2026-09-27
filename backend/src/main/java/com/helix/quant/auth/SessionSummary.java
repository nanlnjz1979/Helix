package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record SessionSummary(String id, boolean current, OffsetDateTime createdAt, OffsetDateTime expiresAt) {
}
