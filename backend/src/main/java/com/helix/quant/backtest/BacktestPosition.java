package com.helix.quant.backtest;

import java.math.BigDecimal;

public record BacktestPosition(
        String symbol,
        String name,
        BigDecimal quantity,
        BigDecimal marketValue,
        BigDecimal costBasis,
        BigDecimal unrealizedPnl,
        BigDecimal weight) {
}
