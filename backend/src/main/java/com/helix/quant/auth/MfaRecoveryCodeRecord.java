package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record MfaRecoveryCodeRecord(String id, String userId, String codeHash,
                                    OffsetDateTime usedAt, OffsetDateTime createdAt) {
}
