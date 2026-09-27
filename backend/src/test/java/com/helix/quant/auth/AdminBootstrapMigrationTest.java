package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AdminBootstrapMigrationTest {
    @Test
    void definesAdminEntitlementsAndSingletonBootstrapGuard() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V031__admin_bootstrap.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("CREATE TABLE IF NOT EXISTS admin_bootstrap_guard")
                    .contains("bootstrapped_at")
                    .contains("ux_users_email_lower")
                    .contains("INSERT INTO roles")
                    .contains("'ADMIN'")
                    .contains("INSERT INTO role_permissions")
                    .contains("INSERT INTO member_categories")
                    .contains("'cat_admin'")
                    .contains("'ADMIN'")
                    .contains("ADMIN_USER_READ")
                    .contains("ADMIN_PASSWORD_RESET")
                    .contains("existing_policy.category_id")
                    .contains("existing_policy.version_no = 1")
                    .contains("ADMIN member category bootstrap state is incomplete");
        }
    }
}
