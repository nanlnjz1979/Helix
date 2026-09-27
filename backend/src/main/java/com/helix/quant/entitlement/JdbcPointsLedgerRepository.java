package com.helix.quant.entitlement;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcPointsLedgerRepository implements PointsLedgerRepository {
    private static final String HOLD_PREFIX = "BACKTEST_HOLD:";
    private static final String SETTLE_PREFIX = "BACKTEST_SETTLE:";
    private static final String REFUND_PREFIX = "BACKTEST_REFUND:";
    private final JdbcOperations jdbc;

    public JdbcPointsLedgerRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public PointsHold hold(String userId, String runId, BigDecimal requestedAmount) {
        if (userId == null || userId.isBlank() || runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("积分冻结主体不能为空");
        }
        BigDecimal amount = requestedAmount == null ? BigDecimal.ZERO : requestedAmount;
        if (amount.signum() < 0) throw new IllegalArgumentException("积分冻结金额不能为负");
        String key = HOLD_PREFIX + runId;
        List<AccountRow> rows = jdbc.query(
                "SELECT id, available_balance, held_balance, version FROM points_accounts WHERE user_id = ? FOR UPDATE",
                this::mapAccount, userId);
        if (rows.isEmpty()) {
            if (amount.signum() == 0) return new PointsHold(null, runId, amount, BigDecimal.ZERO, BigDecimal.ZERO, key);
            throw new PointsInsufficientException(amount, BigDecimal.ZERO);
        }
        AccountRow account = rows.get(0);
        List<BigDecimal> existing = jdbc.query(
                "SELECT amount FROM points_ledger_entries WHERE account_id = ? AND idempotency_key = ?",
                (rs, rowNum) -> rs.getBigDecimal("amount"), account.id(), key);
        if (!existing.isEmpty()) {
            return new PointsHold(account.id(), runId, existing.get(0), account.available(), account.held(), key);
        }
        if (account.available().compareTo(amount) < 0) {
            throw new PointsInsufficientException(amount, account.available());
        }
        BigDecimal availableAfter = account.available().subtract(amount);
        BigDecimal heldAfter = account.held().add(amount);
        int updated = jdbc.update(
                "UPDATE points_accounts SET available_balance = ?, held_balance = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                availableAfter, heldAfter, account.id(), account.version());
        if (updated != 1) throw new IllegalStateException("积分账户版本冲突，请重试");
        try {
            jdbc.update(
                    "INSERT INTO points_ledger_entries (id, account_id, entry_type, amount, balance_after, available_delta, held_delta, source_type, source_id, idempotency_key, created_at) VALUES (?, ?, 'HOLD', ?, ?, ?, ?, 'BACKTEST_RUN', ?, ?, CURRENT_TIMESTAMP)",
                    "ple_" + runId, account.id(), amount, availableAfter, amount.negate(), amount, runId, key);
        } catch (DuplicateKeyException race) {
            throw new IllegalStateException("积分冻结并发冲突，请重试", race);
        }
        return new PointsHold(account.id(), runId, amount, availableAfter, heldAfter, key);
    }

    @Override
    @Transactional
    public PointsSettlement settle(String userId, String runId, BigDecimal actualAmount, String reason) {
        return complete(userId, runId, actualAmount, false, reason == null ? "backtest_succeeded" : reason);
    }

    @Override
    @Transactional
    public PointsSettlement refund(String userId, String runId, String reason) {
        return complete(userId, runId, BigDecimal.ZERO, true, reason == null ? "execution_failed" : reason);
    }

    private PointsSettlement complete(String userId, String runId, BigDecimal requestedActual,
                                      boolean refund, String reason) {
        if (userId == null || userId.isBlank() || runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("积分结算主体不能为空");
        }
        BigDecimal actual = requestedActual == null ? BigDecimal.ZERO : requestedActual;
        if (actual.signum() < 0) throw new IllegalArgumentException("实际积分不能为负");
        List<RunRow> runs = jdbc.query(
                "SELECT quoted_points, held_points FROM backtest_runs WHERE run_id = ? AND owner_id = ? FOR UPDATE",
                (rs, rowNum) -> new RunRow(rs.getBigDecimal("quoted_points"), rs.getBigDecimal("held_points")), runId, userId);
        if (runs.isEmpty()) throw new IllegalArgumentException("回测任务不存在或不属于当前用户");
        RunRow run = runs.get(0);
        BigDecimal held = nz(run.heldPoints());
        BigDecimal quoted = nz(run.quotedPoints());
        if (!refund && actual.compareTo(held) > 0) {
            throw new IllegalArgumentException("实际积分不能超过冻结积分");
        }
        Optional<PointsSettlement> existing = findSettlementForUpdate(runId);
        if (existing.isPresent()) return existing.get();
        String key = (refund ? REFUND_PREFIX : SETTLE_PREFIX) + runId;
        List<AccountRow> accounts = jdbc.query(
                "SELECT id, available_balance, held_balance, version FROM points_accounts WHERE user_id = ? FOR UPDATE",
                this::mapAccount, userId);
        if (accounts.isEmpty()) {
            if (held.signum() != 0) throw new PointsInsufficientException(held, BigDecimal.ZERO);
            return insertSettlement(new PointsSettlement(runId, null, refund ? "REFUNDED" : "SETTLED", quoted,
                    refund ? BigDecimal.ZERO : actual, refund ? BigDecimal.ZERO : held.subtract(actual),
                    BigDecimal.ZERO, reason, key, BigDecimal.ZERO, BigDecimal.ZERO, OffsetDateTime.now()));
        }
        AccountRow account = accounts.get(0);
        BigDecimal charged = refund ? BigDecimal.ZERO : actual;
        BigDecimal released = refund ? BigDecimal.ZERO : held.subtract(actual);
        BigDecimal refunded = refund ? held : BigDecimal.ZERO;
        BigDecimal heldAfter = account.held().subtract(held);
        BigDecimal availableAfter = account.available().add(released).add(refunded);
        if (heldAfter.signum() < 0) throw new IllegalStateException("积分冻结余额不一致");
        int updated = jdbc.update(
                "UPDATE points_accounts SET available_balance = ?, held_balance = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                availableAfter, heldAfter, account.id(), account.version());
        if (updated != 1) throw new IllegalStateException("积分账户版本冲突，请重试");
        if (refund) {
            insertLedger("ple_refund_" + runId, account.id(), "REFUND", refunded.negate(), availableAfter,
                    refunded, refunded.negate(), runId, key);
        } else {
            if (charged.signum() > 0) {
                insertLedger("ple_settle_" + runId, account.id(), "SETTLE", charged, availableAfter,
                        BigDecimal.ZERO, charged.negate(), runId, key);
            }
            if (released.signum() > 0) {
                insertLedger("ple_release_" + runId, account.id(), "RELEASE", released.negate(), availableAfter,
                        released, released.negate(), runId, "BACKTEST_RELEASE:" + runId);
            }
        }
        return insertSettlement(new PointsSettlement(runId, account.id(), refund ? "REFUNDED" : "SETTLED", quoted,
                charged, released, refunded, reason, key, availableAfter, heldAfter, OffsetDateTime.now()));
    }

    private Optional<PointsSettlement> findSettlementForUpdate(String runId) {
        return jdbc.query("SELECT run_id, account_id, status, quoted_points, actual_points, released_points, refunded_points, reason, idempotency_key, created_at FROM points_settlements WHERE run_id = ? FOR UPDATE",
                this::mapSettlement, runId).stream().findFirst();
    }

    private PointsSettlement insertSettlement(PointsSettlement settlement) {
        jdbc.update("INSERT INTO points_settlements (run_id, account_id, status, quoted_points, actual_points, released_points, refunded_points, reason, idempotency_key, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                settlement.runId(), settlement.accountId(), settlement.status(), settlement.quotedPoints(), settlement.actualPoints(),
                settlement.releasedPoints(), settlement.refundedPoints(), settlement.reason(), settlement.idempotencyKey(), settlement.createdAt());
        return settlement;
    }

    private void insertLedger(String id, String accountId, String entryType, BigDecimal amount, BigDecimal availableAfter,
                               BigDecimal availableDelta, BigDecimal heldDelta, String sourceId, String key) {
        jdbc.update("INSERT INTO points_ledger_entries (id, account_id, entry_type, amount, balance_after, available_delta, held_delta, source_type, source_id, idempotency_key, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'BACKTEST_RUN', ?, ?, CURRENT_TIMESTAMP)",
                id, accountId, entryType, amount, availableAfter, availableDelta, heldDelta, sourceId, key);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PointsSettlement> findSettlement(String userId, String runId) {
        return jdbc.query("SELECT s.run_id, s.account_id, s.status, s.quoted_points, s.actual_points, s.released_points, s.refunded_points, s.reason, s.idempotency_key, a.available_balance, a.held_balance, s.created_at FROM points_settlements s LEFT JOIN points_accounts a ON a.id = s.account_id JOIN backtest_runs r ON r.run_id = s.run_id WHERE s.run_id = ? AND r.owner_id = ?",
                (rs, rowNum) -> new PointsSettlement(rs.getString("run_id"), rs.getString("account_id"), rs.getString("status"),
                        rs.getBigDecimal("quoted_points"), rs.getBigDecimal("actual_points"), rs.getBigDecimal("released_points"),
                        rs.getBigDecimal("refunded_points"), rs.getString("reason"), rs.getString("idempotency_key"),
                        rs.getBigDecimal("available_balance"), rs.getBigDecimal("held_balance"), rs.getObject("created_at", OffsetDateTime.class)), runId, userId).stream().findFirst();
    }

    private PointsSettlement mapSettlement(ResultSet rs, int rowNum) throws SQLException {
        return new PointsSettlement(rs.getString("run_id"), rs.getString("account_id"), rs.getString("status"),
                rs.getBigDecimal("quoted_points"), rs.getBigDecimal("actual_points"), rs.getBigDecimal("released_points"),
                rs.getBigDecimal("refunded_points"), rs.getString("reason"), rs.getString("idempotency_key"), null, null,
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private record RunRow(BigDecimal quotedPoints, BigDecimal heldPoints) { }

    private BigDecimal nz(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private AccountRow mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new AccountRow(rs.getString("id"), rs.getBigDecimal("available_balance"),
                rs.getBigDecimal("held_balance"), rs.getLong("version"));
    }

    private record AccountRow(String id, BigDecimal available, BigDecimal held, long version) { }
}
