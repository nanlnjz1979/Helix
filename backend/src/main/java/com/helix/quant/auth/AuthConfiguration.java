package com.helix.quant.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;

@Configuration
public class AuthConfiguration {
    @Bean Clock authClock() { return Clock.systemUTC(); }
    @Bean TotpProvider totpProvider() { return new LibraryTotpProvider(); }
    @Bean MfaSecretCipher mfaSecretCipher(
            @Value("${helix.auth.mfa-encryption-key:}") String encryptionKey) {
        return new MfaSecretCipher(encryptionKey);
    }
    @Bean AuthTokenService authTokenService(
            @Value("${helix.auth.signing-secret:change-me-in-local-only-01234567890123456789}") String secret,
            Clock clock,
            @Value("${helix.auth.access-ttl-seconds:900}") long ttl) { return new AuthTokenService(secret, clock, ttl); }
}
