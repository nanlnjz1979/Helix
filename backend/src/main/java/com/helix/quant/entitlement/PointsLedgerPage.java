package com.helix.quant.entitlement;

import com.helix.quant.strategy.PageInfo;

import java.util.List;

public record PointsLedgerPage(List<PointsLedgerEntry> items, PageInfo page) {
    public PointsLedgerPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
