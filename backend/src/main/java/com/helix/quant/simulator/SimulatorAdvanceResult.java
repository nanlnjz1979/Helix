package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record SimulatorAdvanceResult(
        String schemaVersion,
        String advanceId,
        String sessionId,
        LocalDate tradeDate,
        String status,
        String errorCode,
        long expectedPortfolioStateVersion,
        List<Map<String, Object>> dayTrades,
        Map<String, Object> portfolioState,
        List<Map<String, Object>> warnings,
        OffsetDateTime generatedAt,
        String celeryTaskId,
        List<Map<String, Object>> positionSnapshots) {
}
