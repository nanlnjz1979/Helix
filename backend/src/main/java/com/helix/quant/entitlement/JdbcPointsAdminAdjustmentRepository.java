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
import java.util.UUID;

@Repository
public class JdbcPointsAdminAdjustmentRepository implements PointsAdminAdjustmentRepository {
    private final JdbcOperations jdbc;

    public JdbcPointsAdminAdjustmentRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PointsAdminAdjustmentBatch> findByIdempotency(String idempotencyKey) {
        return jdbc.query("SELECT id, actor_id, idempotency_key, reason, item_count, grant_total, deduct_total, created_at "
                        + "FROM points_admin_adjustment_batches WHERE idempotency_key = ?",
                this::mapBatch, idempotencyKey).stream().findFirst();
    }

    @Override
    @Transactional
    public PointsAdminAdjustmentBatch adjust(String actorId, String idempotencyKey, String reason,
                                             List<PointsAdminAdjustmentItem> requestedItems) {
        Optional<PointsAdminAdjustmentBatch> existing = jdbc.query(
                "SELECT id, actor_id, idempotency_key, reason, item_count, grant_total, deduct_total, created_at "
                        + "FROM points_admin_adjustment_batches WHERE idempotency_key = ? FOR UPDATE",
                this::mapBatch, idempotencyKey).stream().findFirst();
        if (existing.isPresent()) return existing.get().asReplay();

        List<PointsAdminAdjustmentItem> items = requestedItems.stream()
                .sorted(Comparator.comparing(PointsAdminAdjustmentItem::userId))
                .toList();
        List<AccountRow> accounts = new ArrayList<>();
        for (PointsAdminAdjustmentItem item : items) {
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
        BigDecimal deductions = items.stream().map(PointsAdminAdjustmentItem::delta)
                .filter(value -> value.signum() < 0).map(BigDecimal::abs).reduce(BigDecimal.ZERO, BigDecimal::add);
        String batchId = "padj_" + UUID.randomUUID();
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
                "audit_" + UUID.randomUUID(), actorId, batchId, reason, items.size(), items.size(), grants, deductions);
        return new PointsAdminAdjustmentBatch(batchId, actorId, idempotencyKey, reason, items.size(), grants,
                deductions, createdAt, false);
    }

    private PointsAdminAdjustmentBatch mapBatch(ResultSet rs, int rowNum) throws SQLException {
        return new PointsAdminAdjustmentBatch(rs.getString("id"), rs.getString("actor_id"),
                rs.getString("idempotency_key"), rs.getString("reason"), rs.getInt("item_count"),
                rs.getBigDecimal("grant_total"), rs.getBigDecimal("deduct_total"),
                rs.getObject("created_at", OffsetDateTime.class), false);
    }

    private AccountRow mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new AccountRow(rs.getString("id"), rs.getString("user_id"),
                rs.getBigDecimal("available_balance"), rs.getBigDecimal("held_balance"), rs.getLong("version"));
    }

    private record AccountRow(String id, String userId, BigDecimal available, BigDecimal held, long version) {
    }
}
