package com.helix.quant.entitlement;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import com.helix.quant.system.Ids;

/**
 * {@link PointsAdminAdjustmentRepository} 的 JDBC 实现：管理员批量调整积分。
 *
 * <p>整批在一个事务内完成并保证幂等：先按幂等键 FOR UPDATE 查重（命中即回放）；
 * 条目按 userId 升序排序后逐一 FOR UPDATE 锁定账户，并以 version 乐观锁更新，降低死锁概率；
 * 每笔写一条 ADMIN_ADJUSTMENT 流水，最后写一条汇总审计。写库前先整体校验各账户余额充足。
 * 幂等键插入用 ON CONFLICT DO NOTHING，若被并发抢先则回读既有批次。</p>
 */
@Repository
public class JdbcPointsAdminAdjustmentRepository implements PointsAdminAdjustmentRepository {
    private final JdbcOperations jdbc;

    public JdbcPointsAdminAdjustmentRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PointsAdminAdjustmentBatch> findByIdempotency(String idempotencyKey) {
        // 幂等键唯一，至多一条批次
        return jdbc.query("SELECT id, actor_id, idempotency_key, reason, item_count, grant_total, deduct_total, created_at "
                        + "FROM points_admin_adjustment_batches WHERE idempotency_key = ?",
                this::mapBatch, idempotencyKey).stream().findFirst();
    }

    @Override
    @Transactional
    public PointsAdminAdjustmentBatch adjust(String actorId, String idempotencyKey, String reason,
                                             List<PointsAdminAdjustmentItem> requestedItems) {
        // 幂等：FOR UPDATE 锁定幂等键对应批次，命中即回放
        Optional<PointsAdminAdjustmentBatch> existing = jdbc.query(
                "SELECT id, actor_id, idempotency_key, reason, item_count, grant_total, deduct_total, created_at "
                        + "FROM points_admin_adjustment_batches WHERE idempotency_key = ? FOR UPDATE",
                this::mapBatch, idempotencyKey).stream().findFirst();
        if (existing.isPresent()) return existing.get().asReplay();

        // 按 userId 排序后加锁，统一加锁顺序以避免与其他批次互相死锁
        List<PointsAdminAdjustmentItem> items = requestedItems.stream()
                .sorted(Comparator.comparing(PointsAdminAdjustmentItem::userId))
                .toList();
        List<AccountRow> accounts = new ArrayList<>();
        for (PointsAdminAdjustmentItem item : items) {
            // 锁定账户并先整体校验余额，避免写一半才发现某账户不足
            List<AccountRow> rows = jdbc.query(
                    "SELECT id, user_id, available_balance, held_balance, version FROM points_accounts WHERE user_id = ? FOR UPDATE",
                    this::mapAccount, item.userId());
            if (rows.isEmpty()) throw new PointsAdminAdjustmentException("用户积分账户不存在：" + item.userId());
            AccountRow account = rows.get(0);
            BigDecimal after = account.available().add(item.delta());
            if (after.signum() < 0) {
                throw new PointsAdminAdjustmentException("用户可用积分不足：" + item.userId());
            }
            accounts.add(account);
        }

        BigDecimal grants = items.stream().map(PointsAdminAdjustmentItem::delta)
                .filter(value -> value.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
        // 扣减汇总取绝对值，便于审计口径统一
        BigDecimal deductions = items.stream().map(PointsAdminAdjustmentItem::delta)
                .filter(value -> value.signum() < 0).map(BigDecimal::abs).reduce(BigDecimal.ZERO, BigDecimal::add);
        String batchId = Ids.generate("padj_");
        OffsetDateTime createdAt = OffsetDateTime.now();
        int batchInserted = jdbc.update("INSERT INTO points_admin_adjustment_batches "
                        + "(id, actor_id, idempotency_key, reason, item_count, grant_total, deduct_total, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (idempotency_key) DO NOTHING",
                batchId, actorId, idempotencyKey, reason, items.size(), grants, deductions, createdAt);
        if (batchInserted == 0) {
            return findByIdempotency(idempotencyKey).orElseThrow(
                    () -> new IllegalStateException("积分调整幂等批次不存在"));
        }

        for (int index = 0; index < items.size(); index++) {
            PointsAdminAdjustmentItem item = items.get(index);
            AccountRow account = accounts.get(index);
            BigDecimal after = account.available().add(item.delta());
            // 乐观锁：仅当 version 未变才更新，冲突则提示重试
            int updated = jdbc.update("UPDATE points_accounts SET available_balance = ?, version = version + 1, "
                            + "updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                    after, account.id(), account.version());
            if (updated != 1) throw new IllegalStateException("积分账户版本冲突，请重试");
            jdbc.update("INSERT INTO points_ledger_entries "
                            + "(id, account_id, entry_type, amount, balance_after, available_delta, held_delta, "
                            + "source_type, source_id, idempotency_key, created_by, created_at) "
                            + "VALUES (?, ?, 'ADMIN_ADJUSTMENT', ?, ?, ?, 0, 'ADMIN_POINTS_BATCH', ?, ?, ?, ?)",
                    "ple_admin_" + batchId + "_" + index, account.id(), item.delta(), after, item.delta(),
                    batchId, "ADMIN_POINTS_BATCH:" + batchId + ":" + account.userId(), actorId, createdAt);
        }
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, before_json, after_json) "
                        + "VALUES (?, ?, 'POINTS_ADJUST', 'points_batch', ?, ?, 'SUCCESS', "
                        + "jsonb_build_object('itemCount', ?, 'grantTotal', 0, 'deductTotal', 0), "
                        + "jsonb_build_object('itemCount', ?, 'grantTotal', ?, 'deductTotal', ?))",
                Ids.generate("audit_"), actorId, batchId, reason, items.size(), items.size(), grants, deductions);
        return new PointsAdminAdjustmentBatch(batchId, actorId, idempotencyKey, reason, items.size(), grants,
                deductions, createdAt, false);
    }

    /** 映射批次行；replayed 恒为 false（回放标记由调用方设置）。 */
    private PointsAdminAdjustmentBatch mapBatch(ResultSet rs, int rowNum) throws SQLException {
        return new PointsAdminAdjustmentBatch(rs.getString("id"), rs.getString("actor_id"),
                rs.getString("idempotency_key"), rs.getString("reason"), rs.getInt("item_count"),
                rs.getBigDecimal("grant_total"), rs.getBigDecimal("deduct_total"),
                rs.getObject("created_at", OffsetDateTime.class), false);
    }

    /** 映射积分账户行（含 version 乐观锁字段）。 */
    private AccountRow mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new AccountRow(rs.getString("id"), rs.getString("user_id"),
                rs.getBigDecimal("available_balance"), rs.getBigDecimal("held_balance"), rs.getLong("version"));
    }

    /** 账户快照：available 可用余额、held 冻结余额、version 乐观锁版本号。 */
    private record AccountRow(String id, String userId, BigDecimal available, BigDecimal held, long version) {
    }
}
