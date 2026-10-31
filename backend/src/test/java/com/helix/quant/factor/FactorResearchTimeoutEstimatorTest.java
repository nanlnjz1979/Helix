package com.helix.quant.factor;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FactorResearchTimeoutEstimatorTest {
    private final FactorResearchTimeoutEstimator estimator = new FactorResearchTimeoutEstimator();

    @Test
    void appliesMinimumTimeoutToSmallWorkloads() {
        FactorResearchTimeoutEstimator.Estimate estimate = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(0, 0, 0, 0, "factor_evaluation"));

        assertThat(estimate.estimatedSeconds()).isEqualTo(300);
        assertThat(estimate.hardLimitSeconds()).isEqualTo(3600);
        assertThat(estimate.estimateVersion()).isEqualTo("v1");
    }

    @Test
    void increasesTimeoutForLargerPoolsAndLongerWindows() {
        FactorResearchTimeoutEstimator.Estimate small = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(300, 250, 1, 20, "factor_evaluation"));
        FactorResearchTimeoutEstimator.Estimate large = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(5000, 1000, 3, 252, "factor_evaluation"));

        assertThat(large.estimatedSeconds()).isGreaterThan(small.estimatedSeconds());
    }

    @Test
    void capsLargeWorkloadsAndGivesPortfolioRunsAtLeastEvaluationBudget() {
        FactorResearchTimeoutEstimator.Estimate evaluation = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(5000, 5000, 10, 252, "factor_evaluation"));
        FactorResearchTimeoutEstimator.Estimate portfolio = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(5000, 5000, 10, 252, "portfolio_backtest"));

        assertThat(evaluation.estimatedSeconds()).isEqualTo(3600);
        assertThat(portfolio.estimatedSeconds()).isEqualTo(3600);
        assertThat(portfolio.estimatedSeconds()).isGreaterThanOrEqualTo(evaluation.estimatedSeconds());
    }

    @Test
    void budgetsEveryWalkForwardWindowAndCandidateGrid() {
        FactorResearchTimeoutEstimator.Estimate single = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(300, 1000, 1, 252, "portfolio_backtest"));
        FactorResearchTimeoutEstimator.Estimate walkForward = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(
                        300, 1000, 1, 252, "portfolio_backtest", 6, 6, 1000));

        assertThat(walkForward.estimatedSeconds()).isGreaterThan(single.estimatedSeconds());
        assertThat(walkForward.estimateVersion()).isEqualTo("v2");
        assertThat(walkForward.hardLimitSeconds()).isEqualTo(3600);
    }

    @Test
    void keepsTheLegacyEstimateWhenWalkForwardIsNotRequested() {
        FactorResearchTimeoutEstimator.Estimate legacy = estimator.estimate(
                new FactorResearchTimeoutEstimator.Workload(300, 250, 1, 20, "portfolio_backtest", 0, 0, 0));

        assertThat(legacy.estimateVersion()).isEqualTo("v1");
    }

    @Test
    void findsMaximumLookbackInNestedExpression() {
        Map<String, Object> expression = Map.of(
                "op", "add",
                "left", Map.of("op", "lag", "window", 20, "value", Map.of("op", "field", "name", "close")),
                "right", Map.of("op", "rolling_mean", "window", 120, "value", Map.of("op", "field", "name", "volume")));

        assertThat(FactorResearchTimeoutEstimator.maxWindow(expression)).isEqualTo(120);
    }
}
