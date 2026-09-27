package com.helix.quant.auth;

import java.time.OffsetDateTime;

public interface EmailVerificationDelivery {
    void deliverVerification(String email, String token, OffsetDateTime expiresAt);
}
