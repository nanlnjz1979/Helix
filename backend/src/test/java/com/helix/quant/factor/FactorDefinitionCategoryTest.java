package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactorDefinitionCategoryTest {
    @Test
    void normalizesMissingCategoryToOther() {
        assertThat(FactorResearchService.normalizeCategory(null)).isEqualTo("other");
        assertThat(FactorResearchService.normalizeCategory(" ")).isEqualTo("other");
        assertThat(FactorResearchService.normalizeCategory("trend")).isEqualTo("trend");
        assertThat(FactorResearchService.normalizeCategory("other")).isEqualTo("other");
    }

    @Test
    void rejectsUnknownCategories() {
        assertThatThrownBy(() -> FactorResearchService.normalizeCategory("market-cap"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("因子分类无效");
    }

    @Test
    void rejectsCustomAsCategoryBecauseOwnershipIsTrackedSeparately() {
        assertThatThrownBy(() -> FactorResearchService.normalizeCategory("custom"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("因子分类无效");
    }
}
