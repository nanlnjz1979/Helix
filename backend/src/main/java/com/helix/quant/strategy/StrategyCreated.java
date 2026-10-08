package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

/**
 * 策略创建成功后的返回体。创建即产生 1 号版本（{@code draft}），并指向其为当前版本。
 */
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
