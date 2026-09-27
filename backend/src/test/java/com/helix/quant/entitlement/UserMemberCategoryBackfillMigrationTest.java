package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class UserMemberCategoryBackfillMigrationTest {
    @Test
    void assignsDefaultCategoryOnlyToUsersWithoutAnExistingCategory() throws Exception {
        try (var input = getClass().getResourceAsStream(
                "/db/migration/V040__backfill_user_member_categories.sql")) {
            assertThat(input).as("V040 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("INSERT INTO user_member_categories")
                    .contains("category.code = 'STRATEGY_USER'")
                    .contains("WHERE NOT EXISTS")
                    .contains("existing.user_id = u.id")
                    .contains("ON CONFLICT (user_id) DO NOTHING");
        }
    }
}
