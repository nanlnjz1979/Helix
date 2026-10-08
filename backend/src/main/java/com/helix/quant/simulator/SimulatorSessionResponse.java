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
        SourceDateRange sourceDateRange) {

    /** 来源回测的日期区间。 */
    public record SourceDateRange(LocalDate start, LocalDate end) {
    }

    /** 由持久化记录构造响应；cash 取组合状态中的现金，缺失时回退为 initialCapital。 */
    public static SimulatorSessionResponse from(SimulatorSessionRecord session) {
        BigDecimal cash = null;
        if (session.portfolioState() != null && session.portfolioState().get("cash") != null) {
            cash = new BigDecimal(String.valueOf(session.portfolioState().get("cash")));
        }
        if (cash == null) {
            cash = session.initialCapital();
        }
        return new SimulatorSessionResponse(
                session.id(), session.status(), session.sourceBacktestRunId(), session.strategyVersionId(),
                session.entryPoint(), session.startDate(), session.asofDate(), session.initialCapital(), cash,
                session.portfolioStateVersion(), session.symbols(), session.dataset(), session.qwesdkVersion(),
                session.agreementVersion(), session.createdAt(), session.updatedAt(), session.sourceStrategyName(),
                session.sourceDateRangeStart() == null && session.sourceDateRangeEnd() == null ? null
                        : new SourceDateRange(session.sourceDateRangeStart(), session.sourceDateRangeEnd()));
    }
}
