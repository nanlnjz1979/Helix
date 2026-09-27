package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TotpProviderTest {
    @Test
    void verifiesRfc6238SixDigitVectorAtFixedInstant() {
        TotpProvider provider = new LibraryTotpProvider();

        assertThat(provider.matches("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "287082",
                Instant.ofEpochSecond(59))).isTrue();
        assertThat(provider.matches("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "000000",
                Instant.ofEpochSecond(59))).isFalse();
    }

    @Test
    void generatesProvisioningUriWithoutExposingASeparateSecretField() {
        TotpProvider provider = new LibraryTotpProvider();
        String secret = provider.generateSecret();

        assertThat(secret).isNotBlank();
        assertThat(provider.buildUri("Helix", "alice@example.com", secret))
                .startsWith("otpauth://totp/")
                .contains("issuer=Helix")
                .contains("secret=" + secret);
    }
}
