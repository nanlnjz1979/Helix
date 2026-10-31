package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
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
    void exposesExecutionWalkForwardAndAcceptanceDefaults() {
        Map<String, Object> params = FactorResearchService.portfolioParameters(request(null, null, null, null));
        Map<String, Object> execution = map(params.get("execution"));
        Map<String, Object> walkForward = map(params.get("walkForward"));
        Map<String, Object> acceptance = map(params.get("acceptance"));

        assertThat(execution.get("initialCapital")).isEqualTo(1_000_000d);
        assertThat(execution.get("lotSize")).isEqualTo(100);
        assertThat(execution.get("slippageBps")).isEqualTo(5d);
        assertThat(execution.get("maxVolumeParticipation")).isEqualTo(0.1d);
        assertThat(walkForward.get("enabled")).isEqualTo(false);
        assertThat(walkForward.get("trainingMonths")).isEqualTo(36);
        assertThat(walkForward.get("validationMonths")).isEqualTo(12);
        assertThat(walkForward.get("stepMonths")).isEqualTo(12);
        assertThat(walkForward.get("candidateHoldingCounts")).isEqualTo(List.of(10, 20, 30));
        assertThat(acceptance.get("targetAnnualizedReturn")).isEqualTo(0.30d);
        assertThat(acceptance.get("minimumWalkForwardWindows")).isEqualTo(2);
        assertThat(acceptance.get("requireCostModel")).isEqualTo(false);
    }

    @Test
    void acceptsACostAwareWalkForwardConfiguration() {
        FactorPortfolioRunRequest request = new FactorPortfolioRunRequest(
                "factor-v1", "daily", "v1", LocalDate.parse("2020-01-01"),
                LocalDate.parse("2026-12-31"), "none", "monthly", 30, "equal", "000300",
                "cn_a_share",
                new FactorPortfolioRunRequest.Execution(2_000_000d, 0.0003d, 5d, 0.001d,
                        0.00001d, 100, 8d, 0.05d),
                new FactorPortfolioRunRequest.WalkForward(true, 24, 6, 6,
                        List.of(20, 30), List.of("monthly")),
                new FactorPortfolioRunRequest.Acceptance(0.35d, 3, true));

        Map<String, Object> params = FactorResearchService.portfolioParameters(request);
        Map<String, Object> execution = map(params.get("execution"));
        Map<String, Object> walkForward = map(params.get("walkForward"));
        Map<String, Object> acceptance = map(params.get("acceptance"));

        assertThat(params).containsEntry("costModel", "cn_a_share");
        assertThat(execution.get("initialCapital")).isEqualTo(2_000_000d);
        assertThat(execution.get("commissionRate")).isEqualTo(0.0003d);
        assertThat(execution.get("slippageBps")).isEqualTo(8d);
        assertThat(execution.get("maxVolumeParticipation")).isEqualTo(0.05d);
        assertThat(walkForward.get("enabled")).isEqualTo(true);
        assertThat(walkForward.get("trainingMonths")).isEqualTo(24);
        assertThat(walkForward.get("validationMonths")).isEqualTo(6);
        assertThat(walkForward.get("stepMonths")).isEqualTo(6);
        assertThat(walkForward.get("candidateHoldingCounts")).isEqualTo(List.of(20, 30));
        assertThat(walkForward.get("candidateRebalanceFrequencies")).isEqualTo(List.of("monthly"));
        assertThat(acceptance.get("targetAnnualizedReturn")).isEqualTo(0.35d);
        assertThat(acceptance.get("minimumWalkForwardWindows")).isEqualTo(3);
        assertThat(acceptance.get("requireCostModel")).isEqualTo(true);
    }

    @Test
    void rejectsInvalidCostExecutionAndWalkForwardAssumptions() {
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(fullRequest("market", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("成本模型无效");
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(fullRequest("cn_a_share",
                new FactorPortfolioRunRequest.Execution(1_000_000d, 0.0001d, 5d, 0.001d, 0.00002d,
                        0, 5d, 0.1d), null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("整手股数无效");
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(fullRequest("cn_a_share", null,
                new FactorPortfolioRunRequest.WalkForward(true, 36, 12, 6, List.of(30), List.of("monthly")), null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("样本外窗口会重叠");
        assertThatThrownBy(() -> FactorResearchService.portfolioParameters(fullRequest("cn_a_share", null, null,
                new FactorPortfolioRunRequest.Acceptance(1.5d, 2, true))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("目标年化收益超出允许范围");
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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private FactorPortfolioRunRequest request(String frequency, Integer holdings, String weighting, String benchmark) {
        return new FactorPortfolioRunRequest("factor-v1", "daily", "v1",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-03-31"), "none",
                frequency, holdings, weighting, benchmark);
    }

    private FactorPortfolioRunRequest fullRequest(String costModel,
                                                  FactorPortfolioRunRequest.Execution execution,
                                                  FactorPortfolioRunRequest.WalkForward walkForward,
                                                  FactorPortfolioRunRequest.Acceptance acceptance) {
        return new FactorPortfolioRunRequest("factor-v1", "daily", "v1",
                LocalDate.parse("2020-01-01"), LocalDate.parse("2026-12-31"), "none",
                "monthly", 30, "equal", "000300", costModel, execution, walkForward, acceptance);
    }
}
