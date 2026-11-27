package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 内存交易日历夹具：显式声明 2026 国庆休市与 2026-10-08 开市，供单元测试使用，不访问网络。
 *
 * <p>覆盖 2026-09-28 ~ 2026-12-31：其中 2026-10-01~2026-10-07 与周末为休市，其余为开市。
 * 超出该范围的日期视为超出覆盖范围。</p>
 */
public class FakeTradingCalendarClient extends TradingCalendarClient {
    // 与生产快照口径一致：覆盖从 1990 开市到较远的未来，避免 +365 查询窗口越界。
    private static final LocalDate COVERAGE_START = LocalDate.of(1990, 12, 19);
    private static final LocalDate COVERAGE_END = LocalDate.of(2030, 12, 31);
    static final String SNAPSHOT_ID = "fake-snapshot-2026";

    public FakeTradingCalendarClient() {
        super(java.net.URI.create("http://fake.local/api/stocks/trading-calendar/days"),
                java.time.Duration.ofMillis(1000), 1_048_576, java.time.Duration.ofSeconds(300),
                new com.fasterxml.jackson.databind.ObjectMapper());
    }

    @Override
    public TradingCalendarPage fetch(String market, LocalDate start, LocalDate end, String snapshotId) {
        if (!"CN_A".equals(market)) {
            throw new SimulatorTradingCalendarException("交易日历仅支持市场 CN_A");
        }
        if (start.isBefore(COVERAGE_START) || end.isAfter(COVERAGE_END)) {
            throw new SimulatorTradingCalendarException("目标日期超出已发布交易日历覆盖范围");
        }
        if (snapshotId != null && !SNAPSHOT_ID.equals(snapshotId)) {
            throw new SimulatorTradingCalendarException("交易日历快照不一致", "CALENDAR_UNAVAILABLE");
        }
        List<TradingDay> days = new ArrayList<>();
        LocalDate cursor = start;
        while (!cursor.isAfter(end)) {
            days.add(new TradingDay(cursor, isOpen(cursor) ? "open" : "closed"));
            cursor = cursor.plusDays(1);
        }
        return new TradingCalendarPage(SNAPSHOT_ID, days);
    }

    private static boolean isOpen(LocalDate date) {
        if (date.getDayOfWeek() == java.time.DayOfWeek.SATURDAY
                || date.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) {
            return false;
        }
        // 2026 国庆休市：10-01 ~ 10-07
        if (!date.isBefore(LocalDate.of(2026, 10, 1)) && !date.isAfter(LocalDate.of(2026, 10, 7))) {
            return false;
        }
        return true;
    }
}
