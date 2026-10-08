package com.helix.quant.backtest;

import java.math.BigDecimal;

/** 持仓快照中的单个标的：数量、市值、成本、浮动盈亏与权重（金额均以账户基准币计）。 */
public record BacktestPosition(
        String symbol,
        String name,
        BigDecimal quantity,
        BigDecimal marketValue,
        BigDecimal costBasis,
        BigDecimal unrealizedPnl,
        BigDecimal weight) {
}
