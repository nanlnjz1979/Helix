package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AdminMfaResetMigrationTest {
    @Test
    void addsTheDedicatedPermissionToTheAdminPolicy() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V035__admin_mfa_reset.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql)
                    .contains("ADMIN_MFA_RESET")
                    .contains("INSERT INTO permissions")
                    .contains("INSERT INTO role_permissions")
                    .contains("INSERT INTO member_category_policy_versions");
        }
    }
}
