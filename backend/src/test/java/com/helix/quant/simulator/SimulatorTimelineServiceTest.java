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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 时间轴服务的验收重点：
 * <ul>
 *   <li>只返回真实交易日，周末与休市日不得进轴（前端小球数量会直接错）；</li>
 *   <li>每个交易日要能区分「已推进 / 待发布 / 未到」；</li>
 *   <li>当日买入/卖出笔数要来自真实成交流水，不能把被拒委托算成成交；</li>
 *   <li>日历不可用时不得降级成工作日推算；</li>
 *   <li>「已推进」必须有 SUCCEEDED 推进记录为证，账本残留的半截净值点不算。</li>
 * </ul>
 */
class SimulatorTimelineServiceTest {
    // 2026-10-01~10-07 是国庆休市，FakeTradingCalendarClient 会把它们判为 closed，
    // 因此这里从 10-08（周四）开始取连续三个交易日。
    private static final LocalDate MONDAY = LocalDate.of(2026, 10, 8);
    private static final LocalDate TUESDAY = LocalDate.of(2026, 10, 9);
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 10, 12);

    /** 共享 mock：多个 stub 必须打在同一个实例上，否则不会命中。 */
    private final SimulatorDayAdvanceRepository advances = mock(SimulatorDayAdvanceRepository.class);

    @Test
    void marksAdvancedDaysWithTradeCountsAndSkipsClosedDays() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        // 会话水位在 10-09：10-08 与 10-09 两天都已推进成功。
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session(TUESDAY)));
        when(advances.listBySession("sims_1", 0, 500)).thenReturn(List.of(advance(MONDAY), advance(TUESDAY)));

        // 10-08 已推进且有 1 买 1 卖；10-09 已推进但当日无成交。
        when(ledger.listDailyTradeAggregates("sims_1", MONDAY, WEDNESDAY)).thenReturn(List.of(
                new SimulatorLedgerRepository.DailyTradeAggregate(MONDAY, 1, 1)));
        when(ledger.listEquityCurve("sims_1")).thenReturn(List.of(
                equityPoint(MONDAY, "2100000.00", "0.05"),
                equityPoint(TUESDAY, "2110000.00", "0.0047619048")));

        SimulatorTradingCalendarResponse response = service(sessions, ledger).timeline(
                "owner-1", "sims_1", MONDAY, WEDNESDAY);

        List<SimulatorTradingCalendarResponse.TradingDay> days = response.days();
        assertThat(days).extracting(SimulatorTradingCalendarResponse.TradingDay::date)
                .containsExactly(MONDAY, TUESDAY, WEDNESDAY);

        SimulatorTradingCalendarResponse.TradingDay monday = days.get(0);
        assertThat(monday.state()).isEqualTo("advanced");
        assertThat(monday.buyCount()).isEqualTo(1);
        assertThat(monday.sellCount()).isEqualTo(1);
        assertThat(monday.tradeCount()).isEqualTo(2);
        assertThat(monday.equityTotalValue()).isEqualByComparingTo("2100000.00");
        assertThat(monday.dailyReturn()).isEqualByComparingTo("0.05");

        // 已推进但当日无成交：仍是 advanced，成交笔数为 0。
        SimulatorTradingCalendarResponse.TradingDay tuesday = days.get(1);
        assertThat(tuesday.state()).isEqualTo("advanced");
        assertThat(tuesday.tradeCount()).isZero();
    }

    @Test
    void separatesPendingFromFutureDays() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        // 已推进到 10-09，最新就绪交易日为 10-09，因此 10-12 属于「待发布」。
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session(TUESDAY)));
        when(advances.listBySession("sims_1", 0, 500)).thenReturn(List.of(advance(MONDAY), advance(TUESDAY)));
        when(ledger.listDailyTradeAggregates("sims_1", MONDAY, WEDNESDAY)).thenReturn(List.of());
        when(ledger.listEquityCurve("sims_1")).thenReturn(List.of(
                equityPoint(MONDAY, "2100000.00", "0.05"),
                equityPoint(TUESDAY, "2110000.00", "0.0047619048")));

        SimulatorTradingCalendarResponse response = service(sessions, ledger).timeline(
                "owner-1", "sims_1", MONDAY, WEDNESDAY);

        assertThat(response.latestCompleteTradingDate()).isEqualTo(TUESDAY);
        assertThat(response.days()).extracting(SimulatorTradingCalendarResponse.TradingDay::state)
                .containsExactly("advanced", "advanced", "pending");
    }

    @Test
    void ignoresStaleEquityPointsBeyondTheAdvancedWatermark() {
        // 账本里残留了一个未成功推进的净值点（推进回调中途失败）：会话水位停在 10-09，
        // 但 10-12 的净值点已经写入。该日不能被算成「已推进」，否则页面上的
        // 「已推进至」与账户快照会互相矛盾。
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session(TUESDAY)));
        when(advances.listBySession("sims_1", 0, 500)).thenReturn(List.of(advance(MONDAY), advance(TUESDAY)));
        when(ledger.listDailyTradeAggregates("sims_1", MONDAY, WEDNESDAY)).thenReturn(List.of());
        when(ledger.listEquityCurve("sims_1")).thenReturn(List.of(
                equityPoint(MONDAY, "2100000.00", "0.05"),
                equityPoint(TUESDAY, "2110000.00", "0.0047619048"),
                equityPoint(WEDNESDAY, "2120000.00", "0.0047393365")));

        SimulatorTradingCalendarResponse response = service(sessions, ledger).timeline(
                "owner-1", "sims_1", MONDAY, WEDNESDAY);

        SimulatorTradingCalendarResponse.TradingDay stale = response.days().stream()
                .filter(day -> day.date().equals(WEDNESDAY))
                .findFirst()
                .orElseThrow();
        assertThat(stale.state()).isEqualTo("pending");
        assertThat(stale.equityTotalValue()).isNull();
        assertThat(stale.dailyReturn()).isNull();
    }

    @Test
    void ignoresEquityPointsWithoutSucceededAdvanceRecord() {
        // 账本里有净值点，但那天没有 SUCCEEDED 的推进记录（回调中途失败留下的半截数据）。
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session(WEDNESDAY)));
        when(advances.listBySession("sims_1", 0, 500)).thenReturn(List.of(advance(MONDAY)));
        when(ledger.listDailyTradeAggregates("sims_1", MONDAY, WEDNESDAY)).thenReturn(List.of());
        when(ledger.listEquityCurve("sims_1")).thenReturn(List.of(
                equityPoint(MONDAY, "2100000.00", "0.05"),
                equityPoint(TUESDAY, "2110000.00", "0.0047619048")));

        SimulatorTradingCalendarResponse response = service(sessions, ledger).timeline(
                "owner-1", "sims_1", MONDAY, WEDNESDAY);

        // 10-09 有净值点但无 SUCCEEDED 记录 → 不能算已推进。
        SimulatorTradingCalendarResponse.TradingDay tuesday = response.days().stream()
                .filter(day -> day.date().equals(TUESDAY))
                .findFirst()
                .orElseThrow();
        assertThat(tuesday.state()).isNotEqualTo("advanced");
        assertThat(tuesday.equityTotalValue()).isNull();
    }

    @Test
    void returnsNoDaysWhenTradingCalendarIsUnavailable() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        SimulatorLedgerRepository ledger = mock(SimulatorLedgerRepository.class);
        when(sessions.findByIdForOwner("sims_1", "owner-1"))
                .thenReturn(Optional.of(session(MONDAY)));
        when(advances.listBySession("sims_1", 0, 500)).thenReturn(List.of());
        when(ledger.listDailyTradeAggregates(anyString(), any(), any())).thenReturn(List.of());
        when(ledger.listEquityCurve("sims_1")).thenReturn(List.of());

        // 日历不可用：不得降级成工作日推算，必须返回空轴让前端显示「日历不可用」。
        SimulatorTradingDatePlanner unavailable = new SimulatorTradingDatePlanner(
                new TradingCalendarClient(
                        java.net.URI.create("http://calendar.local/api/stocks/trading-calendar/days"),
                        java.time.Duration.ofMillis(200), 1_048_576,
                        java.time.Duration.ofSeconds(1),
                        new com.fasterxml.jackson.databind.ObjectMapper()) {
                    @Override
                    public TradingCalendarPage fetch(String market, LocalDate start, LocalDate end, String snapshotId) {
                        throw new SimulatorTradingCalendarException("日历服务不可用", "CALENDAR_UNAVAILABLE");
                    }
                });

        SimulatorTradingCalendarResponse response = new SimulatorTimelineService(
                sessions, ledger, unavailable, null, advances)
                .timeline("owner-1", "sims_1", MONDAY, WEDNESDAY);

        assertThat(response.days()).isEmpty();
    }

    @Test
    void rejectsSessionsOwnedByAnotherUser() {
        SimulatorSessionRepository sessions = mock(SimulatorSessionRepository.class);
        when(sessions.findByIdForOwner("sims_1", "owner-2")).thenReturn(Optional.empty());

        SimulatorTimelineService service = new SimulatorTimelineService(
                sessions, mock(SimulatorLedgerRepository.class), planner(), null, advances);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.timeline("owner-2", "sims_1", MONDAY, WEDNESDAY))
                .isInstanceOf(SimulatorNotFoundException.class);
    }

    private SimulatorTimelineService service(SimulatorSessionRepository sessions, SimulatorLedgerRepository ledger) {
        return new SimulatorTimelineService(sessions, ledger, planner(), null, advances);
    }

    private SimulatorTradingDatePlanner planner() {
        return new SimulatorTradingDatePlanner(new FakeTradingCalendarClient());
    }

    private SimulatorSessionRecord session(LocalDate asof) {
        return new SimulatorSessionRecord("sims_1", "owner-1", "sv-1", "bt_1", "RUNNING",
                "qwesdk_callback_v1", Map.of("id", "ds-1", "latestCompleteTradingDate", "2026-10-09"),
                List.of(), Map.of(), Map.of(), "code", "sha256:x",
                new BigDecimal("2000000"), MONDAY, asof, Map.of(), 2,
                "1.0.14", "sim-agreement-v1", OffsetDateTime.now(ZoneOffset.UTC),
                OffsetDateTime.now(ZoneOffset.UTC), null, null, null);
    }

    private SimulatorDayAdvanceRecord advance(LocalDate tradeDate) {
        return new SimulatorDayAdvanceRecord("simadv_" + tradeDate, "sims_1", tradeDate, "SUCCEEDED",
                "sims_1:" + tradeDate, Map.of(), null, null, null, Map.of(), 0, 1L,
                OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC));
    }

    private Map<String, Object> equityPoint(LocalDate date, String totalValue, String dailyReturn) {
        return Map.of(
                "tradeDate", date.toString(),
                "cash", "0.00",
                "positionValue", totalValue,
                "totalValue", totalValue,
                "dailyReturn", new BigDecimal(dailyReturn));
    }

    private static String anyString() {
        return org.mockito.ArgumentMatchers.anyString();
    }

    private static LocalDate any() {
        return org.mockito.ArgumentMatchers.any(LocalDate.class);
    }
}
