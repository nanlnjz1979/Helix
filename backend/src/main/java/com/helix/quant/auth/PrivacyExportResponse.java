package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record PrivacyExportResponse(String exportId, String scope, String status,
                                    OffsetDateTime expiresAt, String downloadUrl) {
}
