package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GeneralUserCategoryMigrationTest {
    @Test
    void renamesStrategyUserDisplayNamesWithoutChangingInternalCode() throws Exception {
        try (var input = getClass().getResourceAsStream(
                "/db/migration/V039__rename_strategy_user_display_name.sql")) {
            assertThat(input).as("V039 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("SET name = '一般用户'")
                    .contains("WHERE code = 'STRATEGY_USER'")
                    .doesNotContain("GENERAL_USER");
        }
    }
}
