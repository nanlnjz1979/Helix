package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PointsAdminAdjustmentMigrationTest {
    @Test
    void definesIdempotentAdminAdjustmentBatchTable() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/db/migration/V021__points_admin_adjustment_batches.sql")) {
            assertThat(input).as("V021 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql).contains("points_admin_adjustment_batches")
                    .contains("idempotency_key")
                    .contains("actor_id")
                    .contains("grant_total")
                    .contains("deduct_total")
                    .contains("UNIQUE");
        }
    }
}
