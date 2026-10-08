package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 单笔回测成交明细。side 为 buy/sell；positionEffect 为开平仓方向；金额字段
 * （grossAmount/commission/tax/slippage/netCashFlow/realizedPnl）与 quantity/price 均为
 * BigDecimal（金额精度）。orderId 可空。
 */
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
