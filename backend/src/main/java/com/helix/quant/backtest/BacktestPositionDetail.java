package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.LocalDate;

public record BacktestPositionDetail(
        LocalDate date,
        String symbol,
        String name,
        BigDecimal quantity,
        BigDecimal marketValue,
        BigDecimal costBasis,
        BigDecimal unrealizedPnl,
        BigDecimal weight) {
}
