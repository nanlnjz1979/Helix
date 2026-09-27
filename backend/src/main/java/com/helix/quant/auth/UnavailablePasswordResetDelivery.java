package com.helix.quant.auth;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.time.OffsetDateTime;

@Component
@ConditionalOnProperty(name = "helix.auth.mail.enabled", havingValue = "false", matchIfMissing = true)
public class UnavailablePasswordResetDelivery implements PasswordResetDelivery, EmailVerificationDelivery {
    @Override
    public void deliver(String email, String token, OffsetDateTime expiresAt) {
        throw new PasswordResetDeliveryUnavailableException();
    }

    @Override
    public void deliverVerification(String email, String token, OffsetDateTime expiresAt) {
        throw new PasswordResetDeliveryUnavailableException();
    }
}
