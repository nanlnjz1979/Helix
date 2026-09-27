package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface EmailVerificationRequestRepository {
    EmailVerificationRequestRecord create(EmailVerificationRequestRecord request);
    Optional<EmailVerificationRequestRecord> findByTokenHash(String tokenHash);
    Optional<EmailVerificationRequestRecord> findRecentActive(String userId, String sourceHash,
                                                               OffsetDateTime now, OffsetDateTime since);
    boolean consume(String id, OffsetDateTime now);
}
