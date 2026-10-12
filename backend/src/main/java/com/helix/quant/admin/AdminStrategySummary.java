package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 管理端策略列表行。
 *
 * <p>{@code categories} 为该策略**直接归属**的分类（多对多，可能为空=未分类）。
 * 最近回测指标沿用策略列表口径：只取**同一次成功回测**的收益/回撤/年化与时间，没有成功回测时为 null。</p>
 */
public record AdminStrategySummary(
        String id,
        String name,
        String ownerId,
        String ownerName,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String currentVersionId,
        List<AdminStrategyCategoryRef> categories,
        Double lastTotalReturn,
        Double lastMaxDrawdown,
        Double lastAnnualizedReturn,
        OffsetDateTime lastBacktestAt) {

    public AdminStrategySummary {
        categories = categories == null ? List.of() : List.copyOf(categories);
    }
}
