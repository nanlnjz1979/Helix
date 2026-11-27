package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 单个业务操作内固定快照的不可变交易日历视图。
 *
 * <p>只按需读取分块（最多 366 个自然日），不把整份日历载入内存；后续分块都带同一个
 * {@code snapshotId}。所有方法都不调用 {@code DayOfWeek}，不生成工作日降级日期。</p>
 */
public class TradingCalendarOperation {
    private static final int MAX_SPAN_DAYS = 366;

    private final TradingCalendarClient client;
    private final String market;
    private final String snapshotId;

    TradingCalendarOperation(TradingCalendarClient client, String market, String snapshotId, int maxSpanDays) {
        this.client = client;
        this.market = market;
        this.snapshotId = snapshotId;
        if (maxSpanDays != MAX_SPAN_DAYS) {
            throw new IllegalArgumentException("交易日历分块上限固定为 366 天");
        }
    }

    String snapshotId() {
        return snapshotId;
    }

    /** 区间内逐日状态（按日期升序）。 */
    public List<TradingCalendarClient.TradingDay> days(LocalDate start, LocalDate end) {
        List<TradingCalendarClient.TradingDay> all = new ArrayList<>();
        LocalDate cursor = start;
        while (!cursor.isAfter(end)) {
            LocalDate chunkEnd = chunkEnd(cursor, end);
            all.addAll(client.fetch(market, cursor, chunkEnd, snapshotId).days());
            cursor = chunkEnd.plusDays(1);
        }
        return List.copyOf(all);
    }

    /** 该日是否开市。unknown（投影区）抛 PROJECTED，覆盖外抛 OUT_OF_COVERAGE。 */
    public boolean isOpen(LocalDate date) {
        TradingCalendarClient.TradingDay day = dayOrThrow(date);
        if ("unknown".equals(day.state())) {
            throw new SimulatorTradingCalendarException("目标日期处于工作日投影区，暂不能判定是否开市");
        }
        return "open".equals(day.state());
    }

    /** 从 start 起首个开市日；命中 unknown 抛 PROJECTED，窗口内无开市日抛 NO_OPEN_DAY。 */
    public LocalDate firstOpenOnOrAfter(LocalDate start, int maxCalendarDays) {
        LocalDate cursor = start;
        for (int i = 0; i <= maxCalendarDays; i++) {
            if (i > 0) {
                cursor = cursor.plusDays(1);
            }
            TradingCalendarClient.TradingDay day = dayOrThrow(cursor);
            if ("unknown".equals(day.state())) {
                throw new SimulatorTradingCalendarException("目标日期处于工作日投影区，暂不能判定是否开市");
            }
            if ("open".equals(day.state())) {
                return cursor;
            }
        }
        throw new SimulatorTradingCalendarException("交易日历中未找到可用开市日");
    }

    /** 从 end 起向前取首个开市日；规则同 {@link #firstOpenOnOrAfter}。 */
    public LocalDate lastOpenOnOrBefore(LocalDate end, int maxCalendarDays) {
        LocalDate cursor = end;
        for (int i = 0; i <= maxCalendarDays; i++) {
            if (i > 0) {
                cursor = cursor.minusDays(1);
            }
            TradingCalendarClient.TradingDay day = dayOrThrow(cursor);
            if ("unknown".equals(day.state())) {
                throw new SimulatorTradingCalendarException("目标日期处于工作日投影区，暂不能判定是否开市");
            }
            if ("open".equals(day.state())) {
                return cursor;
            }
        }
        throw new SimulatorTradingCalendarException("交易日历中未找到可用开市日");
    }

    /** 最多返回 limit 个开市日；按需读取分块，达到上限即停；其余同 {@link #firstOpenOnOrAfter}。 */
    public List<LocalDate> openDaysBetween(LocalDate start, LocalDate end, int limit) {
        List<LocalDate> result = new ArrayList<>();
        LocalDate cursor = start;
        while (!cursor.isAfter(end) && result.size() < limit) {
            TradingCalendarClient.TradingDay day = dayOrThrow(cursor);
            if ("unknown".equals(day.state())) {
                throw new SimulatorTradingCalendarException("目标日期处于工作日投影区，暂不能判定是否开市");
            }
            if ("open".equals(day.state())) {
                result.add(cursor);
            }
            cursor = cursor.plusDays(1);
        }
        return List.copyOf(result);
    }

    private TradingCalendarClient.TradingDay dayOrThrow(LocalDate date) {
        // 单日查询固定用 date 本身，避免命中 366 天整段覆盖边界；命中覆盖外即视为超覆盖。
        try {
            List<TradingCalendarClient.TradingDay> chunk = client.fetch(
                    market, date, date, snapshotId).days();
            if (chunk.isEmpty()) {
                throw new SimulatorTradingCalendarException("交易日历查询结果为空");
            }
            return chunk.get(0);
        } catch (SimulatorTradingCalendarException exception) {
            throw new SimulatorTradingCalendarException("目标日期超出已发布交易日历覆盖范围", exception);
        }
    }

    private static LocalDate chunkEnd(LocalDate start, LocalDate end) {
        long span = Math.min((long) (MAX_SPAN_DAYS - 1), end.toEpochDay() - start.toEpochDay());
        LocalDate candidate = start.plusDays(span);
        return candidate.isAfter(end) ? end : candidate;
    }
}
