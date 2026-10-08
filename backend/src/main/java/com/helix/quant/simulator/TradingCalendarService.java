package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 只读交易日历，构造时对传入的交易日集合去重并升序排列后固化，之后不可变。
 *
 * <p>仅提供日历查询，不含时区概念，日期口径为 {@link LocalDate}（交易日当天）。
 * 不访问外部数据源，因此查不到即视为非交易日。</p>
 */
public class TradingCalendarService {
    private final NavigableSet<LocalDate> tradingDays;

    public TradingCalendarService(List<LocalDate> tradingDays) {
        this.tradingDays = new TreeSet<>(Objects.requireNonNull(tradingDays, "tradingDays"));
    }

    /**
     * 判断给定日期是否为交易日。
     *
     * @param day 待判断日期，{@code null} 返回 {@code false}
     */
    public boolean isTradingDay(LocalDate day) {
        return day != null && tradingDays.contains(day);
    }

    /**
     * 返回严格晚于给定日期的最近一个交易日。
     *
     * @param day 基准日期；传 {@code null} 表示取日历中最早的交易日
     * @return 下一个交易日；日历为空、或已无更晚交易日时返回 {@code null}
     */
    public LocalDate nextTradingDay(LocalDate day) {
        if (day == null) {
            return tradingDays.isEmpty() ? null : tradingDays.first();
        }
        return tradingDays.higher(day);
    }
}
