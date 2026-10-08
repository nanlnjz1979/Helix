package com.helix.quant.backtest;

import java.util.List;

/**
 * 成交明细分页结果。紧凑构造器保证 items 非 null，并在 hasNext=false 时清空 nextCursor。
 */
public record BacktestTradePage(List<BacktestTrade> items, String nextCursor, boolean hasNext) {
    public BacktestTradePage {
        items = items == null ? List.of() : List.copyOf(items);
        if (!hasNext) nextCursor = null;
    }
}
