package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

public record StrategyCreated(
        String id,
        String name,
        String strategyType,
        String status,
        String currentVersionId,
        int versionNo,
        String codeHash,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime createdAt) {
}
