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

/**
 * {@link PointsLedgerRepository} 的 JDBC 实现：回测积分冻结/结算/退款账本。
 *
 * <p>账本以幂等键保证同一 runId 的同一动作只落一次账：冻结 BACKTEST_HOLD:、结算 BACKTEST_SETTLE:、
 * 退款 BACKTEST_REFUND:。所有余额变更先对账户行 FOR UPDATE 并按 version 乐观锁更新，
 * 并发冲突抛 IllegalStateException 提示重试。结算/退款还会写 points_settlements 终态记录，
 * 重复调用返回既有结算（幂等）。领域不变量：held_balance 不得为负。</p>
 */
@Repository
public class JdbcPointsLedgerRepository implements PointsLedgerRepository {
    // 冻结/结算/退款三类流水的幂等键前缀（拼 runId 后全局唯一）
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
        // 冻结主体必须明确，避免把积分挂到空主体上
        if (userId == null || userId.isBlank() || runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("积分冻结主体不能为空");
        }
        BigDecimal amount = requestedAmount == null ? BigDecimal.ZERO : requestedAmount;
        if (amount.signum() < 0) throw new IllegalArgumentException("积分冻结金额不能为负");
        String key = HOLD_PREFIX + runId;
        // 锁定账户行，串行化同一账户的并发变更
        List<AccountRow> rows = jdbc.query(
                "SELECT id, available_balance, held_balance, version FROM points_accounts WHERE user_id = ? FOR UPDATE",
                this::mapAccount, userId);
        if (rows.isEmpty()) {
            // 无账户：零金额冻结视为成功占位，非零金额按余额不足处理
            if (amount.signum() == 0) return new PointsHold(null, runId, amount, BigDecimal.ZERO, BigDecimal.ZERO, key);
            throw new PointsInsufficientException(amount, BigDecimal.ZERO);
        }
        AccountRow account = rows.get(0);
        // 幂等：该 runId 已有冻结流水则直接回放既有金额与余额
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
        // 乐观锁更新：可用余额减少、冻结余额增加
        int updated = jdbc.update(
                "UPDATE points_accounts SET available_balance = ?, held_balance = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                availableAfter, heldAfter, account.id(), account.version());
        if (updated != 1) throw new IllegalStateException("积分账户版本冲突，请重试");
        try {
            jdbc.update(
                    "INSERT INTO points_ledger_entries (id, account_id, entry_type, amount, balance_after, available_delta, held_delta, source_type, source_id, idempotency_key, created_at) VALUES (?, ?, 'HOLD', ?, ?, ?, ?, 'BACKTEST_RUN', ?, ?, CURRENT_TIMESTAMP)",
                    "ple_" + runId, account.id(), amount, availableAfter, amount.negate(), amount, runId, key);
        } catch (DuplicateKeyException race) {
            // 并发下另一请求抢先写入同键流水，交由调用方重试
            throw new IllegalStateException("积分冻结并发冲突，请重试", race);
        }
        return new PointsHold(account.id(), runId, amount, availableAfter, heldAfter, key);
    }

    /** 按实际消耗结算冻结积分；reason 为空时用默认原因。 */
    @Override
    @Transactional
    public PointsSettlement settle(String userId, String runId, BigDecimal actualAmount, String reason) {
        return complete(userId, runId, actualAmount, false, reason == null ? "backtest_succeeded" : reason);
    }

    /** 全额退回冻结积分（执行失败场景）；reason 为空时用默认原因。 */
    @Override
    @Transactional
    public PointsSettlement refund(String userId, String runId, String reason) {
        return complete(userId, runId, BigDecimal.ZERO, true, reason == null ? "execution_failed" : reason);
    }

    /**
     * 结算与退款的公共实现。
     *
     * <p>非退款场景下实际消耗不得超过已冻结金额；退款场景下全额释放冻结。
     * 幂等：若该 runId 已有结算记录则直接返回既有结果，不重复变动余额。</p>
     *
     * @param refund true 表示退款（不消耗），false 表示结算
     */
    private PointsSettlement complete(String userId, String runId, BigDecimal requestedActual,
                                      boolean refund, String reason) {
        if (userId == null || userId.isBlank() || runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("积分结算主体不能为空");
        }
        BigDecimal actual = requestedActual == null ? BigDecimal.ZERO : requestedActual;
        if (actual.signum() < 0) throw new IllegalArgumentException("实际积分不能为负");
        // 锁定并校验 run 归属，防止对他人任务结算/退款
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
        // 幂等：已有结算记录直接返回，保证重复调用不重复扣减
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
        // 结算：扣掉实际消耗、退回未用部分；退款：全额退回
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
            // 退款：负的 available_delta 表示可退回冻结额，held 同步减少
            insertLedger("ple_refund_" + runId, account.id(), "REFUND", refunded.negate(), availableAfter,
                    refunded, refunded.negate(), runId, key);
        } else {
            // 结算：先记消耗（SETTLE），再记未用部分的释放（RELEASE，使用独立幂等键）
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

    /** 按 runId 加锁查询既有结算记录，用于幂等判定。 */
    private Optional<PointsSettlement> findSettlementForUpdate(String runId) {
        return jdbc.query("SELECT run_id, account_id, status, quoted_points, actual_points, released_points, refunded_points, reason, idempotency_key, created_at FROM points_settlements WHERE run_id = ? FOR UPDATE",
                this::mapSettlement, runId).stream().findFirst();
    }

    /** 写入结算终态记录（points_settlements）。 */
    private PointsSettlement insertSettlement(PointsSettlement settlement) {
        jdbc.update("INSERT INTO points_settlements (run_id, account_id, status, quoted_points, actual_points, released_points, refunded_points, reason, idempotency_key, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                settlement.runId(), settlement.accountId(), settlement.status(), settlement.quotedPoints(), settlement.actualPoints(),
                settlement.releasedPoints(), settlement.refundedPoints(), settlement.reason(), settlement.idempotencyKey(), settlement.createdAt());
        return settlement;
    }

    /** 写一条回测来源的积分流水；key 为幂等键。 */
    private void insertLedger(String id, String accountId, String entryType, BigDecimal amount, BigDecimal availableAfter,
                               BigDecimal availableDelta, BigDecimal heldDelta, String sourceId, String key) {
        jdbc.update("INSERT INTO points_ledger_entries (id, account_id, entry_type, amount, balance_after, available_delta, held_delta, source_type, source_id, idempotency_key, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'BACKTEST_RUN', ?, ?, CURRENT_TIMESTAMP)",
                id, accountId, entryType, amount, availableAfter, availableDelta, heldDelta, sourceId, key);
    }

    /** 只读查询结算记录；联表带出账户当前余额，并按 run 归属校验防止越权查看。 */
    @Override
    @Transactional(readOnly = true)
    public Optional<PointsSettlement> findSettlement(String userId, String runId) {
        return jdbc.query("SELECT s.run_id, s.account_id, s.status, s.quoted_points, s.actual_points, s.released_points, s.refunded_points, s.reason, s.idempotency_key, a.available_balance, a.held_balance, s.created_at FROM points_settlements s LEFT JOIN points_accounts a ON a.id = s.account_id JOIN backtest_runs r ON r.run_id = s.run_id WHERE s.run_id = ? AND r.owner_id = ?",
                (rs, rowNum) -> new PointsSettlement(rs.getString("run_id"), rs.getString("account_id"), rs.getString("status"),
                        rs.getBigDecimal("quoted_points"), rs.getBigDecimal("actual_points"), rs.getBigDecimal("released_points"),
                        rs.getBigDecimal("refunded_points"), rs.getString("reason"), rs.getString("idempotency_key"),
                        rs.getBigDecimal("available_balance"), rs.getBigDecimal("held_balance"), rs.getObject("created_at", OffsetDateTime.class)), runId, userId).stream().findFirst();
    }

    /** 映射结算行；余额列不在本查询中，置 null。 */
    private PointsSettlement mapSettlement(ResultSet rs, int rowNum) throws SQLException {
        return new PointsSettlement(rs.getString("run_id"), rs.getString("account_id"), rs.getString("status"),
                rs.getBigDecimal("quoted_points"), rs.getBigDecimal("actual_points"), rs.getBigDecimal("released_points"),
                rs.getBigDecimal("refunded_points"), rs.getString("reason"), rs.getString("idempotency_key"), null, null,
                rs.getObject("created_at", OffsetDateTime.class));
    }

    /** run 的报价与实际冻结积分。 */
    private record RunRow(BigDecimal quotedPoints, BigDecimal heldPoints) { }

    /** null 归一为 0。 */
    private BigDecimal nz(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    /** 映射积分账户行（含 version 乐观锁字段）。 */
    private AccountRow mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new AccountRow(rs.getString("id"), rs.getBigDecimal("available_balance"),
                rs.getBigDecimal("held_balance"), rs.getLong("version"));
    }

    /** 账户快照：available 可用余额、held 冻结余额、version 乐观锁版本号。 */
    private record AccountRow(String id, BigDecimal available, BigDecimal held, long version) { }
}
