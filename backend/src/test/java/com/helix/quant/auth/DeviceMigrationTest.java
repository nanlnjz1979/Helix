package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceMigrationTest {
    @Test
    void definesUserScopedDeviceRegistrationAndTokenHashStorage() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V028__devices.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS devices")
                    .contains("user_id")
                    .contains("installation_id")
                    .contains("push_token_hash")
                    .contains("UNIQUE (user_id, installation_id)");
        }
    }
}
