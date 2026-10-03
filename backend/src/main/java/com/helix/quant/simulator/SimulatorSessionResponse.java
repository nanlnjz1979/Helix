package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record SimulatorSessionResponse(
        String id,
        String status,
        String sourceBacktestRunId,
        String strategyVersionId,
        String entryPoint,
        LocalDate startDate,
        LocalDate asofDate,
        BigDecimal initialCapital,
        BigDecimal cash,
        long portfolioStateVersion,
        List<String> symbols,
        Map<String, Object> dataset,
        String qwesdkVersion,
        String agreementVersion,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String sourceStrategyName,
        SourceDateRange sourceDateRange) {

    public record SourceDateRange(LocalDate start, LocalDate end) {
    }

    public static SimulatorSessionResponse from(SimulatorSessionRecord session) {
        BigDecimal cash = null;
        if (session.portfolioState() != null && session.portfolioState().get("cash") != null) {
            cash = new BigDecimal(String.valueOf(session.portfolioState().get("cash")));
        }
        if (cash == null) {
            cash = session.initialCapital();
        }
        return new SimulatorSessionResponse(
                session.id(), session.status(), session.sourceBacktestRunId(), session.strategyVersionId(),
                session.entryPoint(), session.startDate(), session.asofDate(), session.initialCapital(), cash,
                session.portfolioStateVersion(), session.symbols(), session.dataset(), session.qwesdkVersion(),
                session.agreementVersion(), session.createdAt(), session.updatedAt(), session.sourceStrategyName(),
                session.sourceDateRangeStart() == null && session.sourceDateRangeEnd() == null ? null
                        : new SourceDateRange(session.sourceDateRangeStart(), session.sourceDateRangeEnd()));
    }
}
