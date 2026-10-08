package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

/**
 * 策略更新成功后的返回体。更新追加了一个新版本并切换当前版本指针，
 * 因此 {@code versionNo} 为递增后的新版本号。
 */
public record StrategyUpdated(
        String id,
        String name,
        String strategyType,
        String status,
        String currentVersionId,
        int versionNo,
        String codeHash,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime updatedAt) {
}
