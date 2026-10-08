package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 策略详情：当前生效版本的完整信息。
 *
 * @param currentVersionId 当前生效版本 ID
 * @param versionNo        当前版本号
 * @param code             当前版本源码
 * @param parameters       当前版本参数表
 * @param codeHash         当前版本源码哈希
 * @param status           策略状态
 */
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
