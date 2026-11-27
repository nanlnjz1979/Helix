package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 模拟账本仓储：持久化推进产生的成交、持仓快照、净值曲线与风险事件。
 *
 * <p>写入均为幂等（按唯一键 upsert 或 do nothing），以支持 Gateway 回调的重复投递。</p>
 */
public interface SimulatorLedgerRepository {
    /** 写入某交易日的成交明细（按 session_id + id 去重，重复不覆盖）。 */
    void insertTrades(String sessionId, String advanceId, LocalDate tradeDate, List<SimulatorTradeWrite> trades);

    /** 覆盖写入某交易日的持仓快照（按 session_id + trade_date + symbol upsert）。 */
    void upsertPositionSnapshots(String sessionId, LocalDate tradeDate, List<SimulatorPositionWrite> positions);

    /**
     * 覆盖写入某交易日的净值点（按 session_id + trade_date upsert）。
     *
     * <p>不带基准，用于没有基准数据的旧路径。</p>
     */
    void upsertEquityPoint(String sessionId, LocalDate tradeDate, BigDecimal cash, BigDecimal positionValue,
                           BigDecimal totalValue, BigDecimal dailyReturn);

    /**
     * 写入当日净值点并记录基准日收益。
     *
     * <p>{@code benchmarkDailyReturn} 允许为 null：基准是诊断信息，取不到时不该让推进失败。
     * 页面据此显示「本次推进无基准数据」，而不是把超额收益算成 0。</p>
     */
    void upsertEquityPointWithBenchmark(String sessionId, LocalDate tradeDate, BigDecimal cash,
                                         BigDecimal positionValue, BigDecimal totalValue,
                                         BigDecimal dailyReturn, BigDecimal benchmarkDailyReturn);

    /** 写入风险事件（按 id 去重）。 */
    void insertRiskEvents(String sessionId, String advanceId, List<Map<String, Object>> warnings);

    /** 查询某交易日持仓；{@code tradeDate} 为空时取最近一个有快照的交易日。 */
    List<SimulatorPositionWrite> listPositions(String sessionId, LocalDate tradeDate);

    /** 查询成交明细；{@code tradeDate} 为空时跨日按时间倒序返回。 */
    List<SimulatorTradeWrite> listTrades(String sessionId, LocalDate tradeDate, int limit);

    /** 查询严格早于指定日期的最近一条净值总市值，用于计算当日收益率。 */
    Optional<BigDecimal> findPreviousEquityTotalValue(String sessionId, LocalDate beforeDate);

    /** 查询最近一条净值总市值（不限日期），用于资金账户聚合与停止结算。 */
    Optional<BigDecimal> findLatestEquityTotalValue(String sessionId);

    /** 查询完整净值曲线（按交易日升序）。 */
    List<Map<String, Object>> listEquityCurve(String sessionId);

    /** 查询最近的风险事件（按创建时间倒序）。 */
    List<Map<String, Object>> listRiskEvents(String sessionId, int limit);

    /**
     * 按交易日聚合当日成交笔数（买入 / 卖出 / 合计）。
     *
     * <p>时间轴用它给每个交易日的小球定色：有买入为红球、有卖出为绿球、两者都有为半红半绿、
     * 都没有为阳色空心。只统计真实成交（{@code simulator_trades}），不含被风控拒绝的委托，
     * 避免「0 成交」被误判成有委托。</p>
     */
    List<DailyTradeAggregate> listDailyTradeAggregates(String sessionId, LocalDate from, LocalDate to);

    /** 成交写入记录。 */
    record SimulatorTradeWrite(
            String id,
            LocalDate tradeDate,
            String symbol,
            String side,
            BigDecimal quantity,
            BigDecimal price,
            BigDecimal commission,
            BigDecimal tax,
            BigDecimal transferFee,
            java.time.OffsetDateTime executedAt,
            Map<String, Object> raw) {
    }

    /** 某交易日的成交聚合。 */
    record DailyTradeAggregate(
            LocalDate tradeDate,
            int buyCount,
            int sellCount) {

        /** 当日成交总笔数。 */
        public int totalCount() {
            return buyCount + sellCount;
        }
    }

    /** 持仓快照写入记录。 */
    record SimulatorPositionWrite(
            String symbol,
            BigDecimal quantity,
            BigDecimal avgCost,
            BigDecimal marketPrice,
            BigDecimal marketValue) {
    }
}
