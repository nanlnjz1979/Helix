package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record CreateBacktestRequest(
        String strategyVersionId,
        Map<String, Object> parameters,
        List<String> symbols,
        Dataset dataset,
        DateRange dateRange,
        BigDecimal initialCapital,
        String benchmark,
        String costModelVersionId,
        String riskRuleSetVersionId,
        String strategyEntryPoint) {

    public CreateBacktestRequest(String strategyVersionId, Map<String, Object> parameters, Dataset dataset,
                                 DateRange dateRange, BigDecimal initialCapital, String benchmark,
                                 String costModelVersionId, String riskRuleSetVersionId) {
        this(strategyVersionId, parameters, List.of("000001.SZ"), dataset, dateRange, initialCapital, benchmark,
                costModelVersionId, riskRuleSetVersionId, "qwesdk_callback_v1");
    }

    public CreateBacktestRequest(String strategyVersionId, Map<String, Object> parameters, List<String> symbols,
                                 Dataset dataset, DateRange dateRange, BigDecimal initialCapital, String benchmark,
                                 String costModelVersionId, String riskRuleSetVersionId) {
        this(strategyVersionId, parameters, symbols, dataset, dateRange, initialCapital, benchmark,
                costModelVersionId, riskRuleSetVersionId, "qwesdk_callback_v1");
    }

    public record Dataset(String id, String version, String manifestHash, String adjustmentMode) {
    }

    public record DateRange(LocalDate start, LocalDate end) {
    }
}
