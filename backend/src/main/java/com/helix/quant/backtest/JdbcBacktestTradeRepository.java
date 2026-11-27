package com.helix.quant.backtest;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * {@link BacktestTradeRepository} 的 JDBC 实现，操作 {@code backtest_trades} 表。
 * 查询按 run_id + owner_id 联表做归属校验，按 (executed_at, trade_id) 倒序游标分页；
 * date 过滤按东八区（UTC+8）自然日换算为半开区间 {@code [date 00:00+08, 次日 00:00+08)}。
 * {@code replaceForRun} 先删后批插，幂等重写某 run 的全部成交明细。
 */
@Repository
public class JdbcBacktestTradeRepository implements BacktestTradeRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestTradeRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public BacktestTradePage findPage(String runId, String ownerId, String cursor, int pageSize,
                                      String symbol, String side, LocalDate date) {
        Cursor decoded = cursor == null || cursor.isBlank() ? null : Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder(
                "SELECT t.trade_id, t.order_id, t.executed_at, t.symbol, t.name, t.side, t.position_effect, "
                        + "t.quantity, t.price, t.gross_amount, t.commission, t.tax, t.slippage, "
                        + "t.net_cash_flow, t.realized_pnl "
                        + "FROM backtest_trades t JOIN backtest_runs r ON r.run_id = t.run_id "
                        + "WHERE t.run_id = ? AND r.owner_id = ?");
        List<Object> args = new ArrayList<>(List.of(runId, ownerId));
        if (symbol != null) {
            sql.append(" AND t.symbol = ?");
            args.add(symbol);
        }
        if (side != null) {
            sql.append(" AND t.side = ?");
            args.add(side);
        }
        if (date != null) {
            ZoneOffset shanghai = ZoneOffset.ofHours(8);
            sql.append(" AND t.executed_at >= ? AND t.executed_at < ?");
            args.add(date.atStartOfDay().atOffset(shanghai));
            args.add(date.plusDays(1).atStartOfDay().atOffset(shanghai));
        }
        if (decoded != null) {
            // cursor 谓词必须与 ORDER BY 完全一致，否则翻页会丢行或重复行：
            // 先比时间，同时间再比序号；trade_id 是 Worker 自增的纯数字串，
            // 按数值比而不是字典序（字典序 '9' > '10'，会把更早的成交排到前面）。
            // cursor 的 trade_id 是 varchar 参数：必须显式 to_number 转成 numeric，
            // 否则 Postgres 报 "operator does not exist: numeric < text"，翻页直接 500。
            sql.append(" AND (t.executed_at, to_number(t.trade_id, '999999999999')) "
                    + "< (?, to_number(?, '999999999999'))");
            args.add(decoded.executedAt());
            args.add(decoded.tradeId());
        }
        sql.append(" ORDER BY t.executed_at DESC, to_number(t.trade_id, '999999999999') DESC LIMIT ?");
        args.add(pageSize + 1);

        List<BacktestTrade> rows = jdbc.query(sql.toString(), this::mapOne, args.toArray());
        boolean hasNext = rows.size() > pageSize;
        List<BacktestTrade> page = hasNext ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasNext ? Cursor.encode(page.get(page.size() - 1)) : null;
        return new BacktestTradePage(page, nextCursor, hasNext);
    }

    @Override
    public void replaceForRun(String runId, String ownerId, List<BacktestTrade> items) {
        jdbc.update("DELETE FROM backtest_trades WHERE run_id = ? "
                + "AND EXISTS (SELECT 1 FROM backtest_runs WHERE run_id = ? AND owner_id = ?)",
                runId, runId, ownerId);
        if (items == null || items.isEmpty()) return;
        jdbc.batchUpdate("INSERT INTO backtest_trades(run_id, trade_id, order_id, executed_at, symbol, name, side, "
                        + "position_effect, quantity, price, gross_amount, commission, tax, slippage, net_cash_flow, realized_pnl) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                items.stream().map(item -> new Object[]{
                        runId, item.tradeId(), item.orderId(), item.executedAt(), item.symbol(), item.name(), item.side(),
                        item.positionEffect(), item.quantity(), item.price(), item.grossAmount(), item.commission(),
                        item.tax(), item.slippage(), item.netCashFlow(), item.realizedPnl()
                }).toList());
    }

    private BacktestTrade mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new BacktestTrade(
                rs.getString("trade_id"),
                rs.getObject("executed_at", OffsetDateTime.class),
                rs.getString("symbol"),
                rs.getString("name"),
                rs.getString("side"),
                rs.getString("position_effect"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("price"),
                rs.getBigDecimal("gross_amount"),
                rs.getBigDecimal("commission"),
                rs.getBigDecimal("tax"),
                rs.getBigDecimal("slippage"),
                rs.getBigDecimal("net_cash_flow"),
                rs.getBigDecimal("realized_pnl"),
                rs.getString("order_id"));
    }

    private record Cursor(OffsetDateTime executedAt, String tradeId) {
        static String encode(BacktestTrade item) {
            String value = item.executedAt() + "|" + item.tradeId();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                int split = decoded.indexOf('|');
                if (split <= 0 || split == decoded.length() - 1) throw new IllegalArgumentException();
                return new Cursor(OffsetDateTime.parse(decoded.substring(0, split)), decoded.substring(split + 1));
            } catch (RuntimeException exception) {
                throw new BacktestValidationException("交易分页 cursor 不合法");
            }
        }
    }
}
