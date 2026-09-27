package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;
import java.util.Map;

public record StrategyDetail(
        String id,
        String name,
        String description,
        String strategyType,
        String currentVersionId,
        int versionNo,
        String code,
        Map<String, Object> parameters,
        String codeHash,
        String status,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime updatedAt) {
}
