package com.helix.quant.simulator;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link SimulatorCapitalAccountRepository} 的 JDBC 实现（PostgreSQL）。
 *
 * <p>{@code findByUserForUpdate} 走 {@code SELECT ... FOR UPDATE} 行锁，用于串行化同一用户的划拨/结算。</p>
 */
@Repository
public class JdbcSimulatorCapitalAccountRepository implements SimulatorCapitalAccountRepository {
    private static final String ACCOUNT_COLUMNS =
            "user_id, initial_capital, cash_balance, realized_pnl, created_at, updated_at";

    private final JdbcOperations jdbc;

    public JdbcSimulatorCapitalAccountRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<SimulatorCapitalAccount> findByUser(String userId) {
        return jdbc.query("SELECT " + ACCOUNT_COLUMNS + " FROM simulator_capital_accounts WHERE user_id = ?",
                this::mapAccount, userId).stream().findFirst();
    }

    // FOR UPDATE 行锁，需在事务内使用，串行化同一用户的划拨/结算
    @Override
    public Optional<SimulatorCapitalAccount> findByUserForUpdate(String userId) {
        return jdbc.query("SELECT " + ACCOUNT_COLUMNS + " FROM simulator_capital_accounts WHERE user_id = ? FOR UPDATE",
                this::mapAccount, userId).stream().findFirst();
    }

    @Override
    public SimulatorCapitalAccount insertIfAbsent(SimulatorCapitalAccount account) {
        jdbc.update("""
                INSERT INTO simulator_capital_accounts
                (user_id, initial_capital, cash_balance, realized_pnl, created_at, updated_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON CONFLICT (user_id) DO NOTHING
                """,
                account.userId(), account.initialCapital(), account.cashBalance(), account.realizedPnl());
        return account;
    }

    @Override
    public boolean updateBalances(String userId, BigDecimal cashBalance, BigDecimal realizedPnl) {
        int updated = jdbc.update("""
                UPDATE simulator_capital_accounts
                SET cash_balance = ?, realized_pnl = ?, updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """, cashBalance, realizedPnl, userId);
        return updated == 1;
    }

    @Override
    public void appendLedger(SimulatorCapitalLedgerEntry entry) {
        jdbc.update("""
                INSERT INTO simulator_capital_ledger
                (id, user_id, session_id, entry_type, amount, cash_balance_after, note, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                entry.id(), entry.userId(), entry.sessionId(), entry.entryType(), entry.amount(),
                entry.cashBalanceAfter(), entry.note());
    }

    @Override
    public List<SimulatorCapitalLedgerEntry> listLedger(String userId, int limit) {
        return jdbc.query("""
                SELECT id, user_id, session_id, entry_type, amount, cash_balance_after, note, created_at
                FROM simulator_capital_ledger WHERE user_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """, this::mapLedger, userId, limit);
    }

    @Override
    public Map<String, BigDecimal> latestSettleValues(String userId) {
        Map<String, BigDecimal> result = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (session_id) session_id, amount
                FROM simulator_capital_ledger
                WHERE user_id = ? AND entry_type = 'SETTLE'
                ORDER BY session_id, created_at DESC, id DESC
                """,
                (RowCallbackHandler) rs ->
                        result.put(rs.getString("session_id"), rs.getBigDecimal("amount")),
                userId);
        return result;
    }

    // 只按会话维度取流水类型，供历史回填判断缺口
    @Override
    public Map<String, Set<String>> ledgerEntryTypesBySession(String userId) {
        Map<String, Set<String>> result = new HashMap<>();
        jdbc.query("""
                SELECT session_id, entry_type
                FROM simulator_capital_ledger
                WHERE user_id = ? AND session_id IS NOT NULL
                """,
                (RowCallbackHandler) rs ->
                        result.computeIfAbsent(rs.getString("session_id"), key -> new HashSet<>())
                                .add(rs.getString("entry_type")),
                userId);
        return result;
    }

    private SimulatorCapitalAccount mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new SimulatorCapitalAccount(
                rs.getString("user_id"),
                rs.getBigDecimal("initial_capital"),
                rs.getBigDecimal("cash_balance"),
                rs.getBigDecimal("realized_pnl"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }

    private SimulatorCapitalLedgerEntry mapLedger(ResultSet rs, int rowNum) throws SQLException {
        return new SimulatorCapitalLedgerEntry(
                rs.getString("id"),
                rs.getString("user_id"),
                rs.getString("session_id"),
                rs.getString("entry_type"),
                rs.getBigDecimal("amount"),
                rs.getBigDecimal("cash_balance_after"),
                rs.getString("note"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
