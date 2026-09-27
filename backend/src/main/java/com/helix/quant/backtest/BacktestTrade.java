package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record BacktestTrade(
        String tradeId,
        OffsetDateTime executedAt,
        String symbol,
        String name,
        String side,
        String positionEffect,
        BigDecimal quantity,
        BigDecimal price,
        BigDecimal grossAmount,
        BigDecimal commission,
        BigDecimal tax,
        BigDecimal slippage,
        BigDecimal netCashFlow,
        BigDecimal realizedPnl,
        String orderId) {
    public BacktestTrade(String tradeId,
                         OffsetDateTime executedAt,
                         String symbol,
                         String name,
                         String side,
                         String positionEffect,
                         BigDecimal quantity,
                         BigDecimal price,
                         BigDecimal grossAmount,
                         BigDecimal commission,
                         BigDecimal tax,
                         BigDecimal slippage,
                         BigDecimal netCashFlow,
                         BigDecimal realizedPnl) {
        this(tradeId, executedAt, symbol, name, side, positionEffect, quantity, price,
                grossAmount, commission, tax, slippage, netCashFlow, realizedPnl, null);
    }
}
