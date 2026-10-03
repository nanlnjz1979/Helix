package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TradingCalendarServiceTest {
    private final TradingCalendarService calendar = new TradingCalendarService(List.of(
            LocalDate.of(2026, 10, 8),
            LocalDate.of(2026, 10, 9),
            LocalDate.of(2026, 10, 10),
            LocalDate.of(2026, 10, 13)));

    @Test
    void detectsTradingDays() {
        assertThat(calendar.isTradingDay(LocalDate.of(2026, 10, 9))).isTrue();
        assertThat(calendar.isTradingDay(LocalDate.of(2026, 10, 11))).isFalse();
    }

    @Test
    void returnsNextTradingDayAfterWeekend() {
        assertThat(calendar.nextTradingDay(LocalDate.of(2026, 10, 10)))
                .isEqualTo(LocalDate.of(2026, 10, 13));
        assertThat(calendar.nextTradingDay(LocalDate.of(2026, 10, 13))).isNull();
    }
}
