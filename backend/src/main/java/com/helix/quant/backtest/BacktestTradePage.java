package com.helix.quant.backtest;

import java.util.List;

public record BacktestTradePage(List<BacktestTrade> items, String nextCursor, boolean hasNext) {
    public BacktestTradePage {
        items = items == null ? List.of() : List.copyOf(items);
        if (!hasNext) nextCursor = null;
    }
}
