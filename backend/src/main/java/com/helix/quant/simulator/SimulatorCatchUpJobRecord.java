package com.helix.quant.simulator;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record SimulatorCatchUpJobRecord(
        String id,
        String ownerId,
        String sessionId,
        String status,
        List<LocalDate> plannedDates,
        int completedDays,
        LocalDate currentTradeDate,
        String currentAdvanceId,
        String stopReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String claimToken,
        OffsetDateTime claimUntil) {
}
