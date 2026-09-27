package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPointsPricingMigrationTest {
    @Test
    void definesAdminPricingPermissionAndIdempotentPolicyVersionMetadata() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V042__admin_points_pricing_policy.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("ADMIN_POINTS_PRICING_MANAGE")
                    .contains("ALTER TABLE member_category_policy_versions")
                    .contains("created_by")
                    .contains("creation_reason")
                    .contains("creation_idempotency_key")
                    .contains("ux_category_policy_creation_idempotency")
                    .contains("member_category_policy_versions")
                    .contains("role_set");
        }
    }
}
