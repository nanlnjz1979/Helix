package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MfaSecretCipherTest {
    private static final String KEY = Base64.getEncoder().encodeToString(
            "01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));

    @Test
    void encryptsAndDecryptsSecretWithRandomCiphertext() {
        MfaSecretCipher cipher = new MfaSecretCipher(KEY);

        String first = cipher.encrypt("JBSWY3DPEHPK3PXP");
        String second = cipher.encrypt("JBSWY3DPEHPK3PXP");

        assertThat(cipher.decrypt(first)).isEqualTo("JBSWY3DPEHPK3PXP");
        assertThat(cipher.decrypt(second)).isEqualTo("JBSWY3DPEHPK3PXP");
        assertThat(first).startsWith("v1:");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void rejectsTamperedCiphertextAndMissingKey() {
        MfaSecretCipher cipher = new MfaSecretCipher(KEY);
        String encrypted = cipher.encrypt("secret");

        assertThatThrownBy(() -> cipher.decrypt(encrypted.substring(0, encrypted.length() - 1) + "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MfaSecretCipher(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
