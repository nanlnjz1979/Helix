package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactorPortfolioParametersTest {
    @Test
    void usesMonthlyTopThirtyEqualWeightAndCsi300DefaultsWithoutCosts() {
        Map<String, Object> params = FactorResearchService.portfolioParameters(request(null, null, null, null));

        assertThat(params).containsEntry("rebalanceFrequency", "monthly")
                .containsEntry("holdingCount", 30)
                .containsEntry("weighting", "equal")
                .containsEntry("benchmark", "000300")
                .containsEntry("costModel", "none");
    }

    @Test
    void rejectsFrequencyOutsideTheSupportedDailyWeeklyMonthlySet() {
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(request("yearly", 30, "equal", "000300")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("调仓频率无效");
    }

    @Test
    void rejectsHoldingCountsOutsideWorkerBounds() {
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(request("weekly", 201, "equal", "000300")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("持股数量必须介于 1 到 200");
    }

    @Test
    void rejectsUnsupportedWeightsAndBenchmarks() {
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(request("daily", 10, "factor", "000300")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("首版仅支持等权组合");
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(request("daily", 10, "equal", "399300")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("首版仅支持沪深 300 基准");
    }

    private FactorPortfolioRunRequest request(String frequency, Integer holdings, String weighting, String benchmark) {
        return new FactorPortfolioRunRequest("factor-v1", "daily", "v1",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-03-31"), "none",
                frequency, holdings, weighting, benchmark);
    }
}
