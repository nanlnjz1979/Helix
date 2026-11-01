package com.helix.quant.factor;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FactorFinancialDatasetTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void financialDatasetRequestCarriesItsIdentity() {
        FactorResearchRunRequest request = new FactorResearchRunRequest(
                "fv-1", "cn-stock-daily", "2026-10-29-v3",
                Map.of("type", "explicit", "symbols", List.of("600519")),
                java.time.LocalDate.parse("2025-01-01"),
                java.time.LocalDate.parse("2025-12-31"),
                5, "qfq", Map.of(),
                "cn-stock-financials", "2026-10-30-v3");
        assertThat(request.financialDatasetId()).isEqualTo("cn-stock-financials");
        assertThat(request.financialDatasetVersion()).isEqualTo("2026-10-30-v3");
    }

    @Test
    void financialDatasetIsOptionalForPureMarketFactors() {
        FactorResearchRunRequest request = new FactorResearchRunRequest(
                "fv-1", "cn-stock-daily", "2026-10-29-v3",
                Map.of("type", "explicit", "symbols", List.of("600519")),
                java.time.LocalDate.parse("2025-01-01"),
                java.time.LocalDate.parse("2025-12-31"),
                5, "qfq", Map.of(), null, null);
        assertThat(request.financialDatasetId()).isNull();
    }
}
