package com.helix.quant.auth;

import java.util.Optional;

public interface UserRepository {
    Optional<UserRecord> findByEmail(String email);
    Optional<UserRecord> findById(String id);
    UserRecord insert(UserRecord user);
    void markEmailVerified(String userId, java.time.OffsetDateTime verifiedAt);
    void updateCredentials(String userId, String email, String passwordHash,
                           boolean mustChangePassword, java.time.OffsetDateTime passwordChangedAt);
}
