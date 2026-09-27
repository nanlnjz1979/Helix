package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface PasswordChangeChallengeRepository {
    PasswordChangeChallengeRecord create(String userId, OffsetDateTime expiresAt);
    Optional<PasswordChangeChallengeRecord> findById(String id);
    boolean consume(String id);
    void revokeAllForUser(String userId);
}
