package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PrivacyExportMigrationTest {
    @Test
    void migrationStoresOwnerScopedExpiringPayloadsWithOneTimeConsumption() throws Exception {
        String sql = Files.readString(Path.of("src/main/resources/db/migration/V034__privacy_exports.sql"));
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS privacy_exports");
        assertThat(sql).contains("user_id").contains("payload_json").contains("expires_at").contains("downloaded_at");
        assertThat(sql).contains("REFERENCES users(id)");
    }
}
