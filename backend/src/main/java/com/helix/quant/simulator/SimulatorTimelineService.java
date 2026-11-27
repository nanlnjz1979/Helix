package com.helix.quant.simulator;

import com.helix.quant.backtest.BacktestCatalogRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 模拟会话的交易日时间轴：把「交易日历 + 推进水位 + 每日成交 + 每日净值」拼成一串可渲染的节点。
 *
 * <p>前端时间轴需要同时回答三件事：这一天是不是交易日、这一天推进到了没有、这一天买了几笔卖了几笔。
 * 这三类数据分别来自交易日历、会话推进状态和成交流水，单独看任何一类都不够，必须在这里统一口径。</p>
 *
 * <p>关键约束：</p>
 * <ul>
 *   <li>交易日历不可用时不能降级成「按工作日推算」——那会把周末和法定节假日算成交易日。
 *       此时返回 {@code null} 让前端显示「日历不可用」，而不是给出错误的小球。</li>
 *   <li>「待发布」必须用数据集最新就绪交易日判定（{@code latestCompleteTradingDate}），
 *       不能用会话冻结版本的快照值，否则数据发布后前端仍显示待发布。</li>
 * </ul>
 */
@Service
public class SimulatorTimelineService {
    /** 时间轴最多返回的自然日数，防止前端请求跨度过大。 */
    static final int MAX_TIMELINE_DAYS = 120;
    /** 单次查询允许向交易日历请求的最大跨度（与日历服务上限一致）。 */
    private static final int MAX_CALENDAR_SPAN_DAYS = 366;

    private final SimulatorSessionRepository sessions;
    private final SimulatorLedgerRepository ledger;
    private final SimulatorTradingDatePlanner planner;
    private final BacktestCatalogRepository catalog;
    private final SimulatorDayAdvanceRepository advances;

    /** Spring 构造注入入口；多构造器时必须显式标注注入点。 */
    @Autowired
    public SimulatorTimelineService(SimulatorSessionRepository sessions,
                                    SimulatorLedgerRepository ledger,
                                    SimulatorTradingDatePlanner planner,
                                    BacktestCatalogRepository catalog,
                                    SimulatorDayAdvanceRepository advances) {
        this.sessions = sessions;
        this.ledger = ledger;
        this.planner = planner;
        this.catalog = catalog;
        this.advances = advances;
    }

    /** 构造注入用（测试可传 null 依赖做降级断言）。 */
    public SimulatorTimelineService(SimulatorSessionRepository sessions, SimulatorLedgerRepository ledger,
                                    SimulatorTradingDatePlanner planner) {
        this(sessions, ledger, planner, null, null);
    }

    /** 兼容构造器：补上推进记录仓储，缺失时按「无成功推进」处理。 */
    public SimulatorTimelineService(SimulatorSessionRepository sessions, SimulatorLedgerRepository ledger,
                                    SimulatorTradingDatePlanner planner, BacktestCatalogRepository catalog) {
        this(sessions, ledger, planner, catalog, null);
    }

    /**
     * 查询会话的时间轴。
     *
     * @param ownerId 归属校验用用户 id
     * @param sessionId 会话 id
     * @param from 起始自然日（含）；为空则取会话已推进日往前 7 天
     * @param to 结束自然日（含）；为空则取起始日往后 21 天
     */
    public SimulatorTradingCalendarResponse timeline(String ownerId, String sessionId,
                                                     LocalDate from, LocalDate to) {
        if (planner == null || ledger == null) {
            // 时间轴依赖交易日历与账本；缺任一依赖时返回空轴，前端显示「交易日历暂不可用」。
            return new SimulatorTradingCalendarResponse(sessionId, from, to, null, null, null, List.of());
        }
        SimulatorSessionRecord session = sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));

        LocalDate start = from;
        LocalDate end = to;
        if (start == null) {
            // 默认窗口以「已推进日」为锚点，保证时间轴总是围绕当前推进水位展开。
            LocalDate anchor = session.asofDate() != null ? session.asofDate() : session.startDate();
            start = anchor == null ? LocalDate.now() : anchor.minusDays(7);
        }
        if (end == null) {
            end = start.plusDays(21);
        }
        if (end.isBefore(start)) {
            LocalDate swap = start;
            start = end;
            end = swap;
        }
        long span = end.toEpochDay() - start.toEpochDay() + 1;
        if (span > MAX_TIMELINE_DAYS) {
            // 超长窗口直接截断到上限并把尾部对齐到 end，保证「最近的数据」始终可见。
            start = end.minusDays(MAX_TIMELINE_DAYS - 1);
        }

        LocalDate latestComplete = latestCompleteOf(session);
        SimulatorTradingDatePlanner.NextTradeDateResult nextResult =
                planner == null ? null : planner.resolveNextTradeDate(session, latestComplete);

        List<SimulatorTradingCalendarResponse.TradingDay> days = buildDays(
                session, start, end, latestComplete, nextResult);

        return new SimulatorTradingCalendarResponse(
                session.id(), start, end, latestComplete,
                nextResult == null ? null : nextResult.nextTradeDate(),
                nextResult == null ? null : nextResult.status(),
                days);
    }

    /**
     * 逐日构造时间轴节点。
     *
     * <p>三种来源合并：交易日历给「是不是交易日」，会话推进水位给「推进到没有」，
     * 成交与净值给「这一天发生了什么」。日历拿不到时返回空列表而不是降级推算。</p>
     */
    private List<SimulatorTradingCalendarResponse.TradingDay> buildDays(
            SimulatorSessionRecord session,
            LocalDate start,
            LocalDate end,
            LocalDate latestComplete,
            SimulatorTradingDatePlanner.NextTradeDateResult nextResult) {

        List<TradingCalendarClient.TradingDay> calendarDays;
        try {
            calendarDays = planner == null ? List.of() : planner.openRange(start, end);
        } catch (SimulatorTradingCalendarException exception) {
            // 日历不可用时不给错的交易日轴：前端据此显示「交易日历暂不可用」。
            return List.of();
        }

        Map<LocalDate, SimulatorLedgerRepository.DailyTradeAggregate> tradeAggregates =
                new HashMap<>();
        Map<LocalDate, BigDecimal> equityValues = new HashMap<>();
        Map<LocalDate, BigDecimal> dailyReturns = new HashMap<>();
        // 会话实际推进到的日期上界。账本里可能残留未成功推进的净值点（推进回调中途失败，
        // 权益点已写入但会话水位没前进），这些点不属于会话真实状态。
        // 只有不晚于该水位、且该日确实有 SUCCEEDED 推进记录的日期才算「已推进」。
        LocalDate asof = session.asofDate();
        Map<LocalDate, Boolean> succeededDates = succeededDates(session.id(), start, end);
        if (ledger != null) {
            for (SimulatorLedgerRepository.DailyTradeAggregate aggregate
                    : ledger.listDailyTradeAggregates(session.id(), start, end)) {
                tradeAggregates.put(aggregate.tradeDate(), aggregate);
            }
            for (Map<String, Object> point : ledger.listEquityCurve(session.id())) {
                Object date = point.get("tradeDate");
                if (date == null) {
                    continue;
                }
                LocalDate tradeDate;
                try {
                    tradeDate = LocalDate.parse(String.valueOf(date));
                } catch (RuntimeException exception) {
                    continue;
                }
                if (tradeDate.isBefore(start) || tradeDate.isAfter(end)) {
                    continue;
                }
                if (asof != null && tradeDate.isAfter(asof)) {
                    // 超出会话推进水位：账本残留，不作为已推进的依据。
                    continue;
                }
                if (!Boolean.TRUE.equals(succeededDates.get(tradeDate))) {
                    // 没有 SUCCEEDED 推进记录为证，净值点不可信（可能是半途失败留下的）。
                    continue;
                }
                equityValues.put(tradeDate, toDecimal(point.get("totalValue")));
                dailyReturns.put(tradeDate, toDecimal(point.get("dailyReturn")));
            }
        }

        LocalDate nextTradeDate = nextResult == null ? null : nextResult.nextTradeDate();

        List<SimulatorTradingCalendarResponse.TradingDay> days = new ArrayList<>();
        for (TradingCalendarClient.TradingDay calendarDay : calendarDays) {
            LocalDate date = calendarDay.date();
            if (!"open".equals(calendarDay.state())) {
                // 非交易日不进交易日轴；前端只需要交易日。
                continue;
            }
            SimulatorLedgerRepository.DailyTradeAggregate aggregate = tradeAggregates.get(date);
            int buyCount = aggregate == null ? 0 : aggregate.buyCount();
            int sellCount = aggregate == null ? 0 : aggregate.sellCount();
            boolean hasEquity = equityValues.containsKey(date);

            String state;
            if (hasEquity) {
                // 已推进：有净值点即为已成功推进到该交易日。
                state = "advanced";
            } else if (isBeforeLatestComplete(date, latestComplete)) {
                // 交易日已过去、行情也已就绪，但会话还没推进到这里。
                state = "future";
            } else if (latestComplete != null && date.isAfter(latestComplete)) {
                // 行情未发布：数据集还没有这一天的完整数据。
                state = "pending";
            } else if (nextTradeDate != null && date.isBefore(nextTradeDate)) {
                // 已过但没净值点、且早于下一可推进日：属于待推进区间。
                state = "future";
            } else {
                state = "pending";
            }

            days.add(new SimulatorTradingCalendarResponse.TradingDay(
                    date, state, date, buyCount, sellCount, buyCount + sellCount,
                    equityValues.get(date), dailyReturns.get(date)));
        }
        return List.copyOf(days);
    }

    /**
     * 取该会话在区间内成功推进过的交易日。
     *
     * <p>「已推进」必须有 SUCCEEDED 的推进记录为证：账本里的净值点可能被写了一半
     * （推进回调中途失败），只有推进记录状态为 SUCCEEDED 才代表这一天真的推进成功。</p>
     */
    private Map<LocalDate, Boolean> succeededDates(String sessionId, LocalDate start, LocalDate end) {
        Map<LocalDate, Boolean> dates = new HashMap<>();
        if (advances == null) {
            return dates;
        }
        for (SimulatorDayAdvanceRecord record : advances.listBySession(sessionId, 0, 500)) {
            LocalDate tradeDate = record.tradeDate();
            if (tradeDate == null || tradeDate.isBefore(start) || tradeDate.isAfter(end)) {
                continue;
            }
            if ("SUCCEEDED".equalsIgnoreCase(record.status())) {
                dates.put(tradeDate, Boolean.TRUE);
            }
        }
        return dates;
    }

    /**
     * 判定某个交易日是否落在「数据集最新就绪交易日」之前。
     *
     * <p>只有落在最新就绪日之前的交易日才可能已被推进；之后的交易日一律是待发布或未到。</p>
     */
    private static boolean isBeforeLatestComplete(LocalDate date, LocalDate latestComplete) {
        return latestComplete != null && !date.isAfter(latestComplete);
    }

    /** 该数据集 id 下最新就绪版本的最新完整交易日；口径与会话响应保持一致。 */
    private LocalDate latestCompleteOf(SimulatorSessionRecord session) {
        if (catalog != null && session.dataset() != null) {
            Object id = session.dataset().get("id");
            if (id != null) {
                LocalDate latest = catalog.findLatestReadyDataset(String.valueOf(id))
                        .map(record -> record.latestCompleteTradingDate() != null
                                ? record.latestCompleteTradingDate()
                                : record.coverageEnd())
                        .orElse(null);
                if (latest != null) {
                    return latest;
                }
            }
        }
        Object pinned = session.dataset() == null ? null : session.dataset().get("latestCompleteTradingDate");
        if (pinned != null) {
            try {
                return LocalDate.parse(String.valueOf(pinned));
            } catch (RuntimeException ignored) {
                // 冻结版本里没有合法日期时按未知处理。
            }
        }
        return null;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
