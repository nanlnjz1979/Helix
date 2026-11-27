package com.helix.quant.simulator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 模拟器唯一的日期语义层：把会话状态映射为交易日历中的真实开市日。
 *
 * <p>所有方法都通过 {@link TradingCalendarService} 固定同一次业务操作的快照，不调用
 * {@code DayOfWeek}，不生成工作日降级日期。日历不可用、超出覆盖范围、命中工作日投影区、
 * 查询窗口内无已知开市日时抛 {@link SimulatorTradingCalendarException}（其 {@code status()}
 * 用于读路径写入响应字段）。</p>
 */
@Component
public class SimulatorTradingDatePlanner {
    private final TradingCalendarService calendar;

    @Autowired
    public SimulatorTradingDatePlanner(TradingCalendarService calendar) {
        this.calendar = calendar;
    }

    /** 构造注入用（测试可传入内存实现）。 */
    public SimulatorTradingDatePlanner(TradingCalendarClient client) {
        this(new TradingCalendarService(client));
    }

    /** 默认起始日 = 回测结束后的首个开市日。 */
    public LocalDate defaultStartAfterBacktest(LocalDate backtestEnd) {
        return firstOpenOnOrAfter(backtestEnd.plusDays(1));
    }

    /** 校验显式 startDate/tradeDate 是否为开市日；closed 抛 {@link SimulatorNonTradingDayException}。 */
    public void validateStartDate(LocalDate date) {
        TradingCalendarOperation op = open(date);
        if (!op.isOpen(date)) {
            throw new SimulatorNonTradingDayException(date);
        }
    }

    /** date 起的第一个开市日（含 date 当天）。 */
    public LocalDate firstOpenOnOrAfter(LocalDate date) {
        return open(date).firstOpenOnOrAfter(date, 366);
    }

    /** end 向前取的最后一个开市日（含 end 当天）。 */
    public LocalDate lastOpenOnOrBefore(LocalDate end) {
        return open(end).lastOpenOnOrBefore(end, 366);
    }

    /** 从下一可推进交易日到 latestAllowed 之间的开市日（最多 limit 个）。 */
    public List<LocalDate> planCatchUpDates(SimulatorSessionRecord session, LocalDate latestAllowed, int limit) {
        LocalDate next = resolveTradeDate(session);
        if (next.isAfter(latestAllowed)) {
            return List.of();
        }
        return open(next).openDaysBetween(next, latestAllowed, limit);
    }

    /** 未指定 tradeDate 时，会话的下一可推进交易日。 */
    public LocalDate resolveTradeDate(SimulatorSessionRecord session) {
        if (session.asofDate() == null) {
            // 旧会话 startDate 可能落在休市日（如 2026-10-02 国庆），下一可推进日必须是
            // 该日之后的首个开市日，而不是原样返回休市日。
            return firstOpenOnOrAfter(session.startDate());
        }
        return firstOpenOnOrAfter(session.asofDate().plusDays(1));
    }

    /**
     * 读取 [start, end] 区间内逐日的开市状态，供时间轴渲染交易日节点。
     *
     * <p>与其它日期语义方法一致：固定同一快照、不降级成工作日推算；日历不可用、超覆盖、
     * 命中投影区时抛 {@link SimulatorTradingCalendarException}，由调用方决定如何呈现。</p>
     */
    public List<TradingCalendarClient.TradingDay> openRange(LocalDate start, LocalDate end) {
        return open(start).days(start, end);
    }

    /** 计算会话读接口所需的 nextTradeDate 与状态（读路径失败也返回状态，不抛异常）。 */
    public NextTradeDateResult resolveNextTradeDate(SimulatorSessionRecord session, LocalDate latestComplete) {
        LocalDate asof = session.asofDate();
        LocalDate start = session.startDate();
        LocalDate anchor = asof == null ? start : asof.plusDays(1);
        try {
            TradingCalendarOperation op = open(anchor);
            LocalDate latestOpen;
            try {
                latestOpen = latestComplete == null ? null : op.lastOpenOnOrBefore(latestComplete, 366);
            } catch (SimulatorTradingCalendarException exception) {
                latestOpen = null;
            }
            if (asof != null && latestOpen != null && !asof.isBefore(latestOpen)) {
                return new NextTradeDateResult(null, "CAUGHT_UP");
            }
            LocalDate next = op.firstOpenOnOrAfter(anchor, 366);
            if (latestOpen != null && !next.isAfter(latestOpen)) {
                return new NextTradeDateResult(next, "READY");
            }
            if (latestOpen != null) {
                return new NextTradeDateResult(next, "WAITING_FOR_DATA");
            }
            return new NextTradeDateResult(null, "CALENDAR_UNAVAILABLE");
        } catch (SimulatorTradingCalendarException exception) {
            return new NextTradeDateResult(null, exception.status());
        }
    }

    private TradingCalendarOperation open(LocalDate anchor) {
        LocalDate end = anchor.plusDays(365);
        try {
            return calendar.open(anchor, end);
        } catch (SimulatorTradingCalendarException exception) {
            throw exception;
        }
    }

    /** nextTradeDate 计算结果：日期可能为 null，状态为七种枚举之一。 */
    public record NextTradeDateResult(LocalDate nextTradeDate, String status) {
    }
}
