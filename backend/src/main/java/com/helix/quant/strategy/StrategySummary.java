package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;

/**
 * 策略列表项摘要。
 *
 * <p>{@code last*} 系列字段来自该策略最近一次成功（{@code succeeded}）的回测运行，用于卡片展示；
 * 从未成功回测时均为 {@code null}。这些指标与 {@code lastSuccessfulRunId} 取自同一条运行记录，
 * 保证展示的指标与结果链接指向同一次回测。</p>
 */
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
