package com.helix.quant.entitlement;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

/** 积分流水分页结果；items 归一为不可变非空列表。 */
public record PointsLedgerPage(List<PointsLedgerEntry> items, PageInfo page) {
    public PointsLedgerPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
