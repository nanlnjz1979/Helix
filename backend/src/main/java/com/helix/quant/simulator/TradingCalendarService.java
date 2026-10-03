package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.TreeSet;

public class TradingCalendarService {
    private final NavigableSet<LocalDate> tradingDays;

    public TradingCalendarService(List<LocalDate> tradingDays) {
        this.tradingDays = new TreeSet<>(Objects.requireNonNull(tradingDays, "tradingDays"));
    }

    public boolean isTradingDay(LocalDate day) {
        return day != null && tradingDays.contains(day);
    }

    public LocalDate nextTradingDay(LocalDate day) {
        if (day == null) {
            return tradingDays.isEmpty() ? null : tradingDays.first();
        }
        return tradingDays.higher(day);
    }
}
