package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class MfaMigrationTest {
    @Test
    void definesEncryptedMfaStateChallengesAndRecoveryCodeStorage() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V029__mfa.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS user_mfa")
                    .contains("secret_ciphertext")
                    .contains("CREATE TABLE IF NOT EXISTS mfa_challenges")
                    .contains("CREATE TABLE IF NOT EXISTS mfa_recovery_codes")
                    .contains("used_at");
        }
    }
}
