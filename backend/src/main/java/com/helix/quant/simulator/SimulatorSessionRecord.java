package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record SimulatorSessionRecord(
        String id,
        String ownerId,
        String strategyVersionId,
        String sourceBacktestRunId,
        String status,
        String entryPoint,
        Map<String, Object> dataset,
        List<String> symbols,
        Map<String, Object> costModel,
        Map<String, Object> riskRuleSet,
        String strategyCode,
        String strategyCodeHash,
        BigDecimal initialCapital,
        LocalDate startDate,
        LocalDate asofDate,
        Map<String, Object> portfolioState,
        long portfolioStateVersion,
        String qwesdkVersion,
        String agreementVersion,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String sourceStrategyName,
        LocalDate sourceDateRangeStart,
        LocalDate sourceDateRangeEnd) {
}
