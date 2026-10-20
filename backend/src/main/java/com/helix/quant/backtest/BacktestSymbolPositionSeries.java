package com.helix.quant.backtest;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;
import java.util.List;

/**
 * 单个标的的逐日持仓序列。
 *
 * <p>与 {@link BacktestPositionSnapshot}（某一天的持仓列表）是同一个表的两条正交视图：
 * 前者回答「这一天持了什么」，这里回答「这只票哪天持着、值多少钱」。
 * 结果页用它把个股价格线叠到净值图上。</p>
 */
public record BacktestSymbolPositionSeries(
        String symbol,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate from,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate to,
        List<BacktestSymbolPosition> items) {
    public BacktestSymbolPositionSeries {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
