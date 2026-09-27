package com.helix.quant.auth;

import java.time.OffsetDateTime;

public record UserRecord(String id, String email, String passwordHash, String status,
                         boolean mustChangePassword, boolean emailVerified,
                         OffsetDateTime passwordChangedAt,
                         OffsetDateTime createdAt) {
    public UserRecord(String id, String email, String passwordHash, String status,
                      boolean mustChangePassword, OffsetDateTime passwordChangedAt,
                      OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, mustChangePassword, true, passwordChangedAt, createdAt);
    }

    public UserRecord(String id, String email, String passwordHash, String status,
                      OffsetDateTime createdAt) {
        this(id, email, passwordHash, status, false, true, null, createdAt);
    }
}
