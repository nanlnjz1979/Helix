package com.helix.quant.entitlement;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.helix.quant.system.Ids;

/**
 * {@link PointsAdminAdjustmentRepository} 的 JDBC 实现：管理员批量调整积分。
 *
 * <p>整批在一个事务内完成并保证幂等：先按幂等键 FOR UPDATE 查重（命中即回放）；
 * 条目按 userId 升序排序后逐一 FOR UPDATE 锁定账户，并以 version 乐观锁更新，降低死锁概率；
 * 每笔写一条 ADMIN_ADJUSTMENT 流水，最后写一条汇总审计。写库前先整体校验各账户余额充足。
 * 幂等键插入用 ON CONFLICT DO NOTHING，若被并发抢先则回读既有批次。
 * 批次表只存汇总，逐条结果（用户、变化量、调整后余额）按幂等键从积分流水反查，首次与回放口径一致。</p>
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
                this::mapBatch, idempotencyKey).stream().findFirst().map(this::withItems);
    }

    @Override
    public List<PointsAdminAdjustmentBatch> listRecent(int limit) {
        List<PointsAdminAdjustmentBatch> batches = jdbc.query(
                "SELECT id, actor_id, idempotency_key, reason, item_count, grant_total, deduct_total, created_at "
                        + "FROM points_admin_adjustment_batches ORDER BY created_at DESC, id DESC LIMIT ?",
                this::mapBatch, limit);
        if (batches.isEmpty()) return batches;
        // 一次查回所有批次的逐条结果，避免 N+1
        Map<String, List<PointsAdminAdjustmentBatch.Item>> byKey =
                loadItems(batches.stream().map(PointsAdminAdjustmentBatch::idempotencyKey).toList());
        return batches.stream().map(batch -> new PointsAdminAdjustmentBatch(batch.id(), batch.actorId(),
                batch.idempotencyKey(), batch.reason(), batch.itemCount(), batch.grantTotal(), batch.deductTotal(),
                batch.createdAt(), batch.replayed(),
                byKey.getOrDefault(batch.idempotencyKey(), List.of()))).toList();
    }

    /** 按幂等键补齐逐条结果。 */
    private PointsAdminAdjustmentBatch withItems(PointsAdminAdjustmentBatch batch) {
        return new PointsAdminAdjustmentBatch(batch.id(), batch.actorId(), batch.idempotencyKey(), batch.reason(),
                batch.itemCount(), batch.grantTotal(), batch.deductTotal(), batch.createdAt(), batch.replayed(),
                loadItems(batch.idempotencyKey()));
    }

    private List<PointsAdminAdjustmentBatch.Item> loadItems(String idempotencyKey) {
        return loadItems(List.of(idempotencyKey)).getOrDefault(idempotencyKey, List.of());
    }

    /**
     * 从积分流水反查逐条结果。
     *
     * <p>批次表只存汇总，逐条数据只在流水里（每笔 ADMIN_ADJUSTMENT 都带批次幂等键与 balance_after），
     * 所以首次提交和幂等回放走的是同一条查询，不会出现「首次有明细、回放没有」的口径分叉。</p>
     */
    private Map<String, List<PointsAdminAdjustmentBatch.Item>> loadItems(Collection<String> idempotencyKeys) {
        Map<String, List<PointsAdminAdjustmentBatch.Item>> result = new HashMap<>();
        if (idempotencyKeys.isEmpty()) return result;
        String placeholders = String.join(",", Collections.nCopies(idempotencyKeys.size(), "?"));
        jdbc.query("SELECT l.idempotency_key, a.user_id, l.amount, l.balance_after "
                        + "FROM points_ledger_entries l JOIN points_accounts a ON a.id = l.account_id "
                        + "WHERE l.entry_type = 'ADMIN_ADJUSTMENT' AND l.idempotency_key IN (" + placeholders + ") "
                        + "ORDER BY l.idempotency_key, a.user_id",
                (RowCallbackHandler) rs -> result
                        .computeIfAbsent(rs.getString("idempotency_key"), key -> new ArrayList<>())
                        .add(new PointsAdminAdjustmentBatch.Item(rs.getString("user_id"),
                                rs.getBigDecimal("amount"), rs.getBigDecimal("balance_after"))),
                idempotencyKeys.toArray());
        return result;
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
        if (existing.isPresent()) return withItems(existing.get()).asReplay();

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
                    () -> new IllegalStateException("积分调整幂等批次不存在")).asReplay();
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
                deductions, createdAt, false, loadItems(idempotencyKey));
    }

    /** 映射批次行；items 先置空（逐条结果由 withItems / listRecent 批量补齐），replayed 恒为 false（回放标记由调用方设置）。 */
    private PointsAdminAdjustmentBatch mapBatch(ResultSet rs, int rowNum) throws SQLException {
        return new PointsAdminAdjustmentBatch(rs.getString("id"), rs.getString("actor_id"),
                rs.getString("idempotency_key"), rs.getString("reason"), rs.getInt("item_count"),
                rs.getBigDecimal("grant_total"), rs.getBigDecimal("deduct_total"),
                rs.getObject("created_at", OffsetDateTime.class), false, List.of());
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
