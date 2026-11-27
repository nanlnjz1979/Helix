package com.helix.quant.simulator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * {@link SimulatorLedgerRepository} 的 JDBC 实现（PostgreSQL）。
 *
 * <p>写入使用 {@code ON CONFLICT ... DO NOTHING / DO UPDATE} 保证幂等，配合 Gateway 回调的重复投递；
 * 金额以 {@link BigDecimal} 往返，JSON 列以 jsonb 存储。</p>
 */
@Repository
public class JdbcSimulatorLedgerRepository implements SimulatorLedgerRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcSimulatorLedgerRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public void insertTrades(String sessionId, String advanceId, LocalDate tradeDate, List<SimulatorTradeWrite> trades) {
        for (SimulatorTradeWrite trade : trades) {
            jdbc.update("""
                    INSERT INTO simulator_trades
                    (id, session_id, advance_id, trade_date, symbol, side, quantity, price,
                     commission, tax, transfer_fee, executed_at, raw_json)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                    ON CONFLICT (session_id, id) DO NOTHING
                    """,
                    trade.id(), sessionId, advanceId, tradeDate, trade.symbol(), trade.side(),
                    trade.quantity(), trade.price(), trade.commission(), trade.tax(), trade.transferFee(),
                    trade.executedAt(), json(trade.raw()));
        }
    }

    @Override
    public void upsertPositionSnapshots(String sessionId, LocalDate tradeDate, List<SimulatorPositionWrite> positions) {
        for (SimulatorPositionWrite position : positions) {
            jdbc.update("""
                    INSERT INTO simulator_position_snapshots
                    (session_id, trade_date, symbol, quantity, avg_cost, market_price, market_value)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (session_id, trade_date, symbol) DO UPDATE SET
                        quantity = EXCLUDED.quantity,
                        avg_cost = EXCLUDED.avg_cost,
                        market_price = EXCLUDED.market_price,
                        market_value = EXCLUDED.market_value
                    """,
                    sessionId, tradeDate, position.symbol(), position.quantity(), position.avgCost(),
                    position.marketPrice(), position.marketValue());
        }
    }

    @Override
    public void upsertEquityPoint(String sessionId, LocalDate tradeDate, BigDecimal cash, BigDecimal positionValue,
                                  BigDecimal totalValue, BigDecimal dailyReturn) {
        upsertEquityPointWithBenchmark(sessionId, tradeDate, cash, positionValue, totalValue, dailyReturn, null);
    }

    /**
     * 写入当日净值点与基准日收益。
     *
     * <p>基准收益允许为 null：Worker 取不到指数时不影响推进成功，
     * 页面据此显示「本次推进无基准数据」而不是把超额收益算成 0。</p>
     */
    @Override
    public void upsertEquityPointWithBenchmark(String sessionId, LocalDate tradeDate, BigDecimal cash,
                                                 BigDecimal positionValue, BigDecimal totalValue,
                                                 BigDecimal dailyReturn, BigDecimal benchmarkDailyReturn) {
        jdbc.update("""
                INSERT INTO simulator_equity_curve
                (session_id, trade_date, cash, position_value, total_value, daily_return, benchmark_daily_return)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (session_id, trade_date) DO UPDATE SET
                    cash = EXCLUDED.cash,
                    position_value = EXCLUDED.position_value,
                    total_value = EXCLUDED.total_value,
                    daily_return = EXCLUDED.daily_return,
                    benchmark_daily_return = EXCLUDED.benchmark_daily_return
                """, sessionId, tradeDate, cash, positionValue, totalValue, dailyReturn, benchmarkDailyReturn);
    }

    // 风险事件 id 由 advanceId + 序号确定性拼接，重复回调经 ON CONFLICT DO NOTHING 天然去重
    @Override
    public void insertRiskEvents(String sessionId, String advanceId, List<Map<String, Object>> warnings) {
        int index = 0;
        for (Map<String, Object> warning : warnings) {
            if (warning == null) {
                continue;
            }
            String message = String.valueOf(warning.getOrDefault("message", warning.getOrDefault("code", "warning")));
            String id = "simrisk_" + advanceId + "_" + (index++);
            jdbc.update("""
                    INSERT INTO simulator_risk_events (id, session_id, advance_id, severity, message)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO NOTHING
                    """, id, sessionId, advanceId, "info", message);
        }
    }

    @Override
    public List<SimulatorPositionWrite> listPositions(String sessionId, LocalDate tradeDate) {
        if (tradeDate == null) {
            tradeDate = jdbc.query("""
                    SELECT trade_date FROM simulator_position_snapshots
                    WHERE session_id = ? ORDER BY trade_date DESC LIMIT 1
                    """, (rs, rowNum) -> rs.getObject("trade_date", LocalDate.class), sessionId)
                    .stream().findFirst().orElse(null);
            if (tradeDate == null) {
                return List.of();
            }
        }
        LocalDate date = tradeDate;
        return jdbc.query("""
                SELECT symbol, quantity, avg_cost, market_price, market_value
                FROM simulator_position_snapshots
                WHERE session_id = ? AND trade_date = ?
                ORDER BY symbol
                """, (rs, rowNum) -> new SimulatorPositionWrite(
                rs.getString("symbol"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("avg_cost"),
                rs.getBigDecimal("market_price"),
                rs.getBigDecimal("market_value")), sessionId, date);
    }

    @Override
    public List<SimulatorTradeWrite> listTrades(String sessionId, LocalDate tradeDate, int limit) {
        if (tradeDate != null) {
            return jdbc.query("""
                    SELECT id, trade_date, symbol, side, quantity, price, commission, tax, transfer_fee, executed_at, raw_json
                    FROM simulator_trades
                    WHERE session_id = ? AND trade_date = ?
                    ORDER BY id DESC
                    LIMIT ?
                    """, tradeMapper(), sessionId, tradeDate, limit);
        }
        return jdbc.query("""
                SELECT id, trade_date, symbol, side, quantity, price, commission, tax, transfer_fee, executed_at, raw_json
                FROM simulator_trades
                WHERE session_id = ?
                ORDER BY trade_date DESC, id DESC
                LIMIT ?
                """, tradeMapper(), sessionId, limit);
    }

    @Override
    public java.util.Optional<BigDecimal> findPreviousEquityTotalValue(String sessionId, LocalDate beforeDate) {
        return jdbc.query("""
                SELECT total_value FROM simulator_equity_curve
                WHERE session_id = ? AND trade_date < ?
                ORDER BY trade_date DESC
                LIMIT 1
                """, (rs, rowNum) -> rs.getBigDecimal("total_value"), sessionId, beforeDate)
                .stream().findFirst();
    }

    @Override
    public java.util.Optional<BigDecimal> findLatestEquityTotalValue(String sessionId) {
        return jdbc.query("""
                SELECT total_value FROM simulator_equity_curve
                WHERE session_id = ?
                ORDER BY trade_date DESC
                LIMIT 1
                """, (rs, rowNum) -> rs.getBigDecimal("total_value"), sessionId)
                .stream().findFirst();
    }

    // raw_json 仅用于落库归档，查询时不反序列化，统一回填空 Map
    private org.springframework.jdbc.core.RowMapper<SimulatorTradeWrite> tradeMapper() {
        return (rs, rowNum) -> new SimulatorTradeWrite(
                rs.getString("id"),
                rs.getObject("trade_date", LocalDate.class),
                rs.getString("symbol"),
                rs.getString("side"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("price"),
                rs.getBigDecimal("commission"),
                rs.getBigDecimal("tax"),
                rs.getBigDecimal("transfer_fee"),
                rs.getObject("executed_at", java.time.OffsetDateTime.class),
                Map.of());
    }

    @Override
    public List<Map<String, Object>> listEquityCurve(String sessionId) {
        return jdbc.query("""
                SELECT trade_date, cash, position_value, total_value, daily_return, benchmark_daily_return
                FROM simulator_equity_curve
                WHERE session_id = ?
                ORDER BY trade_date
                """, (rs, rowNum) -> {
            Map<String, Object> point = new java.util.LinkedHashMap<>();
            point.put("tradeDate", rs.getObject("trade_date", LocalDate.class).toString());
            point.put("cash", rs.getBigDecimal("cash"));
            point.put("positionValue", rs.getBigDecimal("position_value"));
            point.put("totalValue", rs.getBigDecimal("total_value"));
            point.put("dailyReturn", rs.getBigDecimal("daily_return"));
            // 基准日收益可能为 null：旧数据与取不到基准的推进都没有它。
            point.put("benchmarkDailyReturn", rs.getBigDecimal("benchmark_daily_return"));
            return point;
        }, sessionId);
    }

    @Override
    public List<SimulatorLedgerRepository.DailyTradeAggregate> listDailyTradeAggregates(
            String sessionId, LocalDate from, LocalDate to) {
        // 只统计真实成交行；side 由撮合写入，取值 buy/sell，未知值计入 sell 会失真，故排除。
        return jdbc.query("""
                SELECT trade_date,
                       COUNT(*) FILTER (WHERE side = 'buy') AS buy_count,
                       COUNT(*) FILTER (WHERE side = 'sell') AS sell_count
                FROM simulator_trades
                WHERE session_id = ? AND trade_date >= ? AND trade_date <= ?
                GROUP BY trade_date
                ORDER BY trade_date
                """, (rs, rowNum) -> new SimulatorLedgerRepository.DailyTradeAggregate(
                rs.getObject("trade_date", LocalDate.class),
                rs.getInt("buy_count"),
                rs.getInt("sell_count")), sessionId, from, to);
    }

    @Override
    public List<Map<String, Object>> listRiskEvents(String sessionId, int limit) {
        return jdbc.query("""
                SELECT id, advance_id, severity, message, created_at
                FROM simulator_risk_events
                WHERE session_id = ?
                ORDER BY created_at DESC
                LIMIT ?
                """, (rs, rowNum) -> {
            Map<String, Object> event = new java.util.LinkedHashMap<>();
            event.put("id", rs.getString("id"));
            event.put("advanceId", rs.getString("advance_id"));
            event.put("severity", rs.getString("severity"));
            event.put("message", rs.getString("message"));
            event.put("createdAt", rs.getObject("created_at", java.time.OffsetDateTime.class));
            return event;
        }, sessionId, limit);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException exception) {
            throw new SimulatorValidationException("模拟成交 JSON 无法序列化");
        }
    }
}
