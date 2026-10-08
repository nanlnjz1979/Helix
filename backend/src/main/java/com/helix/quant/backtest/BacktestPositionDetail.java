package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 持仓明细记录（按日期落库的原始行）：日期 + 单标的的数量/市值/成本/浮盈/权重。 */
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
