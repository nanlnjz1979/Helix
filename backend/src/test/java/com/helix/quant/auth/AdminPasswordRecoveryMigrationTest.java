package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPasswordRecoveryMigrationTest {
    @Test
    void definesPasswordLifecycleAndRecoveryStorage() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V032__admin_password_recovery.sql")) {
            assertThat(input).as("V032 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql)
                    .contains("must_change_password")
                    .contains("password_changed_at")
                    .contains("password_change_challenges")
                    .contains("last_reset_nonce");
        }
    }
}
