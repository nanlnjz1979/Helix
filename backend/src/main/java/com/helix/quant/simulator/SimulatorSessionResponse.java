package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 模拟会话对外响应体，由 {@link SimulatorSessionRecord} 映射而来（不含策略代码等内部字段）。 */
public record SimulatorSessionResponse(
        String id,
        String status,
        String sourceBacktestRunId,
        String strategyVersionId,
        String entryPoint,
        LocalDate startDate,
        LocalDate asofDate,
        BigDecimal initialCapital,
        BigDecimal cash,
        long portfolioStateVersion,
        List<String> symbols,
        Map<String, Object> dataset,
        String qwesdkVersion,
        String agreementVersion,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String sourceStrategyName,
        SourceDateRange sourceDateRange,
        // 该数据集当前最新就绪版本的「最新完整交易日」。
        // 与 dataset.latestCompleteTradingDate（会话冻结版本的快照值）不同：会话会跟随更新的
        // 数据集版本推进，前端估算「推进到最新」范围时必须按这个值，否则预览比实际能推的天数少。
        LocalDate latestCompleteTradingDate,
        // 后端按交易日历计算的下一可推进交易日；日历不可用时为 null。
        LocalDate nextTradeDate,
        // 下一交易日的可用状态：READY / WAITING_FOR_DATA / CAUGHT_UP / CALENDAR_UNAVAILABLE /
        // OUT_OF_COVERAGE / PROJECTED / NO_OPEN_DAY。日历不可用或缺失时为 null。
        String nextTradeDateStatus) {

    /** 来源回测的日期区间。 */
    public record SourceDateRange(LocalDate start, LocalDate end) {
    }

    /** 由持久化记录构造响应；cash 取组合状态中的现金，缺失时回退为 initialCapital。 */
    public static SimulatorSessionResponse from(SimulatorSessionRecord session) {
        return from(session, null);
    }

    /**
     * 构造响应，并带上该数据集当前最新就绪版本的最新完整交易日。
     *
     * @param latestCompleteTradingDate 最新就绪版本的完整交易日；拿不到时回退为会话冻结版本的值
     */
    public static SimulatorSessionResponse from(SimulatorSessionRecord session,
                                                 LocalDate latestCompleteTradingDate) {
        return from(session, latestCompleteTradingDate, null, null);
    }

    /**
     * 构造响应，并带上该数据集当前最新就绪版本的最新完整交易日与下一交易日信息。
     *
     * @param latestCompleteTradingDate 最新就绪版本的完整交易日；拿不到时回退为会话冻结版本的值
     * @param nextTradeDate             后端按交易日历计算的下一可推进交易日；日历不可用时为 null
     * @param nextTradeDateStatus       {@code nextTradeDate} 的可用状态；日历不可用时为错误状态枚举
     */
    public static SimulatorSessionResponse from(SimulatorSessionRecord session,
                                                LocalDate latestCompleteTradingDate,
                                                LocalDate nextTradeDate,
                                                String nextTradeDateStatus) {
        BigDecimal cash = null;
        if (session.portfolioState() != null && session.portfolioState().get("cash") != null) {
            cash = new BigDecimal(String.valueOf(session.portfolioState().get("cash")));
        }
        if (cash == null) {
            cash = session.initialCapital();
        }
        LocalDate latest = latestCompleteTradingDate;
        if (latest == null && session.dataset() != null) {
            Object pinned = session.dataset().get("latestCompleteTradingDate");
            if (pinned != null) {
                try {
                    latest = LocalDate.parse(String.valueOf(pinned));
                } catch (RuntimeException ignored) {
                    // 冻结版本里没有合法日期时保持 null，前端按未知处理。
                }
            }
        }
        return new SimulatorSessionResponse(
                session.id(), session.status(), session.sourceBacktestRunId(), session.strategyVersionId(),
                session.entryPoint(), session.startDate(), session.asofDate(), session.initialCapital(), cash,
                session.portfolioStateVersion(), session.symbols(), session.dataset(), session.qwesdkVersion(),
                session.agreementVersion(), session.createdAt(), session.updatedAt(), session.sourceStrategyName(),
                session.sourceDateRangeStart() == null && session.sourceDateRangeEnd() == null ? null
                        : new SourceDateRange(session.sourceDateRangeStart(), session.sourceDateRangeEnd()),
                latest, nextTradeDate, nextTradeDateStatus);
    }
}
