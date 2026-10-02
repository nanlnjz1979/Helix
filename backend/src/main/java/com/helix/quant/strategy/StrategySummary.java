package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

public record StrategySummary(
        String id,
        String name,
        String description,
        String status,
        String currentVersionId,
        String strategyType,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime updatedAt,
        Double lastTotalReturn,
        Double lastMaxDrawdown,
        Double lastAnnualizedReturn,
        String lastSuccessfulRunId,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime lastBacktestAt) {
}
