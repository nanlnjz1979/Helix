package com.helix.quant.strategy;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 策略列表项摘要。
 *
 * <p>{@code last*} 系列字段来自该策略最近一次成功（{@code succeeded}）的回测运行，用于卡片展示；
 * 从未成功回测时均为 {@code null}。这些指标与 {@code lastSuccessfulRunId} 取自同一条运行记录，
 * 保证展示的指标与结果链接指向同一次回测。</p>
 *
 * <p>{@code categories} 是该策略当前归属的分类（多对多，可能为空）；用户端只读展示，用户不能修改。</p>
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
        OffsetDateTime lastBacktestAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate lastBacktestStartDate,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate lastBacktestEndDate,
        String lastBacktestDatasetVersion,
        Integer lastBacktestStrategyVersionNo,
        List<StrategyCategoryRef> categories) {

    public StrategySummary {
        categories = categories == null ? List.of() : List.copyOf(categories);
    }
}
