package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordResetMigrationTest {
    @Test
    void definesOneTimeHashedResetRequestStorage() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V033__password_reset.sql")) {
            assertThat(input).as("V033 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql)
                    .contains("password_reset_requests")
                    .contains("token_hash")
                    .contains("expires_at")
                    .contains("used_at")
                    .contains("source_hash")
                    .contains("UNIQUE (token_hash)");
        }
    }
}
