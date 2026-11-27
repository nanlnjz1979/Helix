package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

class SimulatorTradingCalendarTest {

    private final SimulatorTradingDatePlanner planner =
            new SimulatorTradingDatePlanner(new FakeTradingCalendarClient());

    @Test
    void defaultStartSkipsNationalDayHolidayToOctoberEight() {
        // 回测结束 2026-10-01（周四）→ 默认起始日应为 2026-10-08（国庆休市后首个开市日）
        assertThat(planner.defaultStartAfterBacktest(LocalDate.of(2026, 10, 1)))
                .isEqualTo(LocalDate.of(2026, 10, 8));
    }

    @Test
    void validateStartDateRejectsClosedDay() {
        assertThatThrownBy(() -> planner.validateStartDate(LocalDate.of(2026, 10, 2)))
                .isInstanceOf(SimulatorNonTradingDayException.class);
    }

    @Test
    void validateStartDateAcceptsOpenDay() {
        planner.validateStartDate(LocalDate.of(2026, 10, 8));
    }

    @Test
    void firstOpenOnOrAfterSkipsWeekendAndHoliday() {
        // 2026-10-02 是周五休市，10-03/04 周末，10-05~07 休市 → 首个开市日 10-08
        assertThat(planner.firstOpenOnOrAfter(LocalDate.of(2026, 10, 2)))
                .isEqualTo(LocalDate.of(2026, 10, 8));
    }

    @Test
    void lastOpenOnOrBeforeNormalizesDownToOpenDay() {
        // 2026-10-10 是周六 → 归一化为 2026-10-09（周五）
        assertThat(planner.lastOpenOnOrBefore(LocalDate.of(2026, 10, 10)))
                .isEqualTo(LocalDate.of(2026, 10, 9));
    }

    @Test
    void oldSessionWithClosedStartDateResolvesToOctoberEight() {
        // 旧会话 startDate=2026-10-02（休市）、asofDate=null：空请求体推进应落到 2026-10-08
        SimulatorSessionRecord session = new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                Map.of(), List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 2), null,
                SimulatorSessionService.initialPortfolioState(new BigDecimal("100000")), 0L,
                "1.0.14", SimulatorSessionService.AGREEMENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
        assertThat(planner.resolveTradeDate(session)).isEqualTo(LocalDate.of(2026, 10, 8));
    }

    @Test
    void nextTradeDateStatusReadyWhenWithinLatestComplete() {
        SimulatorSessionRecord session = new SimulatorSessionRecord(
                "sims_1", "owner-1", "sv-1", "bt_1", "RUNNING", "qwesdk_callback_v1",
                Map.of(), List.of("000651"), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("100000"), LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 8),
                SimulatorSessionService.initialPortfolioState(new BigDecimal("100000")), 0L,
                "1.0.14", SimulatorSessionService.AGREEMENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
        SimulatorTradingDatePlanner.NextTradeDateResult result =
                planner.resolveNextTradeDate(session, LocalDate.of(2026, 10, 9));
        assertThat(result.nextTradeDate()).isEqualTo(LocalDate.of(2026, 10, 9));
        assertThat(result.status()).isEqualTo("READY");
    }

    @Test
    void explicitStartDateBeforeCoverageThrowsCalendarException() {
        assertThatThrownBy(() -> planner.validateStartDate(LocalDate.of(1980, 1, 1)))
                .isInstanceOf(SimulatorTradingCalendarException.class);
    }
}
