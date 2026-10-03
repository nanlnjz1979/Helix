package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record SimulatorAccountSummary(
        String id,
        String status,
        String sourceBacktestRunId,
        LocalDate startDate,
        LocalDate asofDate,
        BigDecimal initialCapital,
        BigDecimal cash,
        long portfolioStateVersion,
        OffsetDateTime updatedAt) {
}
