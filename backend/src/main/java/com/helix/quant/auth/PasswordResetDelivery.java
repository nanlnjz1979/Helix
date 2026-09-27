package com.helix.quant.auth;

import java.time.OffsetDateTime;

public interface PasswordResetDelivery {
    void deliver(String email, String token, OffsetDateTime expiresAt);
}
