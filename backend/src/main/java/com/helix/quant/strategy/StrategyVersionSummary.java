package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

public record StrategyVersionSummary(
        String id,
        int versionNo,
        String status,
        String codeHash,
        String templateVersionId,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime createdAt) {
}
