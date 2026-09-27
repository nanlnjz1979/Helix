package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record PrivacyExport(String id, String userId, String scope, String payloadJson,
                            OffsetDateTime expiresAt, OffsetDateTime downloadedAt,
                            OffsetDateTime createdAt) {
}
