package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FactorLibraryMigrationTest {
    @Test
    void addsCategoriesAndTheNextBuiltInFactorSetWithoutChangingOlderMigrations() throws Exception {
        String migration = Files.readString(Path.of("src/main/resources/db/migration/V057__expand_factor_library.sql"), StandardCharsets.UTF_8);

        assertThat(migration).contains("ADD COLUMN category VARCHAR(32)", "DEFAULT 'custom'");
        assertThat(migration).contains("factor_momentum_20", "'trend'")
                .contains("factor_reversal_1", "'reversal'")
                .contains("factor_volatility_20", "'volatility'")
                .contains("factor_avg_amount_20", "'liquidity'");
        assertThat(migration).contains("factor_momentum_120", "factor_reversal_20", "factor_volatility_60",
                "factor_avg_amount_60", "factor_avg_turnover_60", "factor_amount_change_20",
                "factor_turnover_change_20", "factor_volume_change_20", "factor_close_ma_deviation_20",
                "factor_avg_range_20");
        assertThat(migration).contains("rolling_std", "rolling_mean", "lag");
    }

    @Test
    void migratesCustomCategoryToOtherWithoutRewritingAppliedMigration() throws Exception {
        String migration = Files.readString(Path.of("src/main/resources/db/migration/V058__rename_custom_factor_category.sql"), StandardCharsets.UTF_8);

        assertThat(migration).contains("UPDATE factor_definitions", "SET category = 'other'", "WHERE category = 'custom'")
                .contains("'trend', 'reversal', 'volatility', 'liquidity', 'size', 'other'")
                .contains("ALTER COLUMN category SET DEFAULT 'other'");
    }
}
