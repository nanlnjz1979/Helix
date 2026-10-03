package com.helix.quant.simulator;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

public record SimulatorDayAdvanceRecord(
        String id,
        String sessionId,
        LocalDate tradeDate,
        String status,
        String idempotencyKey,
        Map<String, Object> request,
        String gatewayRequestId,
        String celeryTaskId,
        String errorCode,
        Map<String, Object> resultSummary,
        long portfolioStateVersionBefore,
        Long portfolioStateVersionAfter,
        OffsetDateTime createdAt,
        OffsetDateTime finishedAt) {
}
