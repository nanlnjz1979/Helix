package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Execution Gateway 回调回传的单日推进结果（SimAdvanceResult，schemaVersion 1.0）。
 *
 * <p>{@code expectedPortfolioStateVersion} 用于乐观锁校验：必须等于会话当前组合版本，
 * 否则拒绝落库并抛状态冲突。{@code status} 为 {@code succeeded} 时 {@code portfolioState} 必填。</p>
 */
public record SimulatorAdvanceResult(
        String schemaVersion,
        String advanceId,
        String sessionId,
        LocalDate tradeDate,
        String status,
        String errorCode,
        // 执行失败的真实原因，必须原样透传到页面，不能只保留错误码。
        String errorMessage,
        // 乐观锁期望版本，服务端据此校验并自增
        long expectedPortfolioStateVersion,
        List<Map<String, Object>> dayTrades,
        // 推进后的组合状态快照（现金、持仓等）
        Map<String, Object> portfolioState,
        List<Map<String, Object>> warnings,
        OffsetDateTime generatedAt,
        String celeryTaskId,
        List<Map<String, Object>> positionSnapshots,
        // 当日委托统计：signalCount 是策略当日产出的委托总数，rejectionCount 是其中被风控拒绝的
        // 数量。有了这两个值，页面才能区分「策略当日无信号」与「有委托但被风控拒绝」——
        // 只看 dayTradeCount=0 无法判断策略是否正常。缺省按 0 处理（兼容旧 Worker 回调）。
        Integer signalCount,
        Integer rejectionCount,
        Integer filledOrderCount,
        // 当日基准（沪深300）收益率。页面要比较「回测 vs 实盘」必须有基准：
        // 只有绝对收益时，行情不利会被误读成策略失效。旧 Worker 不带该字段时为 null。
        BigDecimal benchmarkDailyReturn) {

    /**
     * 兼容旧 Worker 回调的构造器：缺少委托统计字段时按 0 处理。
     *
     * <p>新 Worker 会带 {@code signalCount}/{@code rejectionCount}，但旧版本容器仍在跑，
     * 不能因为新增字段就拒收它的回调。</p>
     */
    public SimulatorAdvanceResult(
            String schemaVersion,
            String advanceId,
            String sessionId,
            LocalDate tradeDate,
            String status,
            String errorCode,
            String errorMessage,
            long expectedPortfolioStateVersion,
            List<Map<String, Object>> dayTrades,
            Map<String, Object> portfolioState,
            List<Map<String, Object>> warnings,
            OffsetDateTime generatedAt,
            String celeryTaskId,
            List<Map<String, Object>> positionSnapshots) {
        this(schemaVersion, advanceId, sessionId, tradeDate, status, errorCode, errorMessage,
                expectedPortfolioStateVersion, dayTrades, portfolioState, warnings, generatedAt,
                celeryTaskId, positionSnapshots, null, null, null, null);
    }

    /**
     * 兼容只带委托统计、尚未带基准的中间版本回调。
     *
     * <p>Worker 加基准字段是有版本的部署过程：旧容器仍在跑，不能因为新增字段就拒收它的回调。</p>
     */
    public SimulatorAdvanceResult(
            String schemaVersion,
            String advanceId,
            String sessionId,
            LocalDate tradeDate,
            String status,
            String errorCode,
            String errorMessage,
            long expectedPortfolioStateVersion,
            List<Map<String, Object>> dayTrades,
            Map<String, Object> portfolioState,
            List<Map<String, Object>> warnings,
            OffsetDateTime generatedAt,
            String celeryTaskId,
            List<Map<String, Object>> positionSnapshots,
            Integer signalCount,
            Integer rejectionCount,
            Integer filledOrderCount) {
        this(schemaVersion, advanceId, sessionId, tradeDate, status, errorCode, errorMessage,
                expectedPortfolioStateVersion, dayTrades, portfolioState, warnings, generatedAt,
                celeryTaskId, positionSnapshots, signalCount, rejectionCount, filledOrderCount, null);
    }

    /** 当日委托总数；旧回调未带该字段时按 0。 */
    public int signalCountOrZero() {
        return signalCount == null ? 0 : Math.max(signalCount, 0);
    }

    /** 当日被拒委托数；旧回调未带该字段时按 0。 */
    public int rejectionCountOrZero() {
        return rejectionCount == null ? 0 : Math.max(rejectionCount, 0);
    }

    /**
     * 当日基准收益率；旧回调未带该字段时为 null。
     *
     * <p>返回 null 表示「本次推进没有基准数据」，而不是「基准收益为零」——
     * 两者在页面上必须区分：前者不能算超额收益，后者可以。</p>
     */
    public BigDecimal benchmarkDailyReturnOrNull() {
        return benchmarkDailyReturn;
    }
}
