package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface PasswordResetRequestRepository {
    PasswordResetRequestRecord create(PasswordResetRequestRecord request);
    Optional<PasswordResetRequestRecord> findByTokenHash(String tokenHash);
    Optional<PasswordResetRequestRecord> findRecentActive(String userId, String sourceHash,
                                                           OffsetDateTime now, OffsetDateTime since);
    boolean consume(String id, OffsetDateTime now);
}
