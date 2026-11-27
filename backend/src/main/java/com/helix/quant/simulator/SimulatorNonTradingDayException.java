package com.helix.quant.simulator;

import java.time.LocalDate;

/**
 * 显式指定的 {@code startDate} 或 {@code tradeDate} 落在非交易日（休市）。
 *
 * <p>由 {@link SimulatorExceptionHandler} 映射为 400 {@code NON_TRADING_DAY}。</p>
 */
public class SimulatorNonTradingDayException extends RuntimeException {
    private final LocalDate date;

    public SimulatorNonTradingDayException(LocalDate date) {
        super(date + " 为非交易日，请选择交易日历中的开市日");
        this.date = date;
    }

    public LocalDate date() {
        return date;
    }
}
