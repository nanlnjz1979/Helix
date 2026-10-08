package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

/**
 * 策略历史版本摘要（用于版本列表）。
 *
 * @param versionNo         版本号，从 1 起单调递增
 * @param status            版本状态（如 {@code draft}）
 * @param codeHash          该版本源码哈希
 * @param templateVersionId 派生来源的模板版本 ID，非模板派生时为 {@code null}
 */
public record StrategyVersionSummary(
        String id,
        int versionNo,
        String status,
        String codeHash,
        String templateVersionId,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime createdAt) {
}
