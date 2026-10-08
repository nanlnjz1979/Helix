package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BacktestTimeoutEstimatorTest {
    private final BacktestTimeoutEstimator estimator = new BacktestTimeoutEstimator();

    @Test
    void estimatesMoreTimeForLargerStockPoolsAndLongerPeriods() {
        int small = estimator.estimateSeconds(10, 250);
        int largePool = estimator.estimateSeconds(200, 250);
        int longerPeriod = estimator.estimateSeconds(10, 1_250);

        assertThat(largePool).isGreaterThan(small);
        assertThat(longerPeriod).isGreaterThan(small);
    }

    @Test
    void clampsEstimatedBudgetToWorkerLimits() {
        assertThat(estimator.estimateSeconds(1, 1)).isEqualTo(300);
        assertThat(estimator.estimateSeconds(5_000, 2_500)).isEqualTo(3_600);
    }

    @Test
    void estimatesAutomaticUniverseFromManifestRowsAndTradingDays() {
        Map<String, Object> manifest = Map.of(
                "coverage", Map.of("tradingDays", 250),
                "components", Map.of("daily", Map.of("tables", Map.of("qfq", "stock_daily_qfq_v"))),
                "rowCounts", Map.of("stock_daily_qfq_v", 250_000));
        CreateBacktestRequest request = new CreateBacktestRequest(
                "sv-1", Map.of(), List.of(),
                new CreateBacktestRequest.Dataset("daily", "v1", "sha256:manifest", "前复权"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-01-31")),
                new BigDecimal("100000"), "000300.SH", null, null);

        BacktestTimeoutEstimator.Estimate estimate = estimator.estimate(request, manifest);

        assertThat(estimate.symbolCount()).isEqualTo(1_000);
        assertThat(estimate.seconds()).isGreaterThan(300).isLessThan(3_600);
    }
}
