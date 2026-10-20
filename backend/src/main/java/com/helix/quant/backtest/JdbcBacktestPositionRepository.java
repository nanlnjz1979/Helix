package com.helix.quant.backtest;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * {@link BacktestPositionRepository} 的 JDBC 实现，操作 {@code backtest_position_snapshots} 表。
 * 查询按 run_id + owner_id 联表 {@code backtest_runs} 做归属校验；date 为空时取该 run 的最大交易日快照。
 * {@code replaceForRun} 先删后批插，幂等重写某 run 的全部持仓快照。
 */
@Repository
public class JdbcBacktestPositionRepository implements BacktestPositionRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestPositionRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BacktestPositionSnapshot> findSnapshot(String runId, String ownerId, LocalDate date) {
        StringBuilder sql = new StringBuilder(
                "SELECT p.trade_date, p.symbol, p.name, p.quantity, p.market_value, p.cost_basis, "
                        + "p.unrealized_pnl, p.weight FROM backtest_position_snapshots p "
                        + "JOIN backtest_runs r ON r.run_id = p.run_id "
                        + "WHERE p.run_id = ? AND r.owner_id = ?");
        List<Object> args = new ArrayList<>(List.of(runId, ownerId));
        if (date == null) {
            sql.append(" AND p.trade_date = (SELECT MAX(p2.trade_date) FROM backtest_position_snapshots p2 WHERE p2.run_id = ?)");
            args.add(runId);
        } else {
            sql.append(" AND p.trade_date = ?");
            args.add(date);
        }
        sql.append(" ORDER BY p.symbol ASC");
        List<BacktestPosition> rows = jdbc.query(sql.toString(), this::mapOne, args.toArray());
        if (rows.isEmpty()) return Optional.empty();
        LocalDate snapshotDate = date == null
                ? jdbc.queryForObject("SELECT MAX(trade_date) FROM backtest_position_snapshots WHERE run_id = ?",
                LocalDate.class, runId)
                : date;
        return Optional.of(new BacktestPositionSnapshot(snapshotDate, rows, null));
    }

    @Override
    public List<BacktestSymbolPosition> findBySymbol(String runId, String ownerId, String symbol) {
        // 与 findSnapshot 同一套归属校验：联 backtest_runs 比对 owner_id，
        // 否则只要猜到 runId 就能读到别人的持仓价格。
        return jdbc.query(
                "SELECT p.trade_date, p.quantity, p.market_value FROM backtest_position_snapshots p "
                        + "JOIN backtest_runs r ON r.run_id = p.run_id "
                        + "WHERE p.run_id = ? AND r.owner_id = ? AND p.symbol = ? "
                        + "ORDER BY p.trade_date ASC",
                (rs, rowNum) -> new BacktestSymbolPosition(
                        rs.getObject("trade_date", LocalDate.class),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("market_value")),
                runId, ownerId, symbol);
    }

    @Override
    public boolean hasSnapshots(String runId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM backtest_position_snapshots WHERE run_id = ?)",
                Boolean.class,
                runId);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public void replaceForRun(String runId, String ownerId, List<BacktestPositionDetail> items) {
        jdbc.update("DELETE FROM backtest_position_snapshots WHERE run_id = ? "
                + "AND EXISTS (SELECT 1 FROM backtest_runs WHERE run_id = ? AND owner_id = ?)",
                runId, runId, ownerId);
        if (items == null || items.isEmpty()) return;
        jdbc.batchUpdate("INSERT INTO backtest_position_snapshots(run_id, trade_date, symbol, name, quantity, "
                        + "market_value, cost_basis, unrealized_pnl, weight) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                items.stream().map(item -> new Object[]{
                        runId, item.date(), item.symbol(), item.name(), item.quantity(), item.marketValue(),
                        item.costBasis(), item.unrealizedPnl(), item.weight()
                }).toList());
    }

    private BacktestPosition mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new BacktestPosition(rs.getString("symbol"), rs.getString("name"),
                rs.getBigDecimal("quantity"), rs.getBigDecimal("market_value"), rs.getBigDecimal("cost_basis"),
                rs.getBigDecimal("unrealized_pnl"), rs.getBigDecimal("weight"));
    }
}
