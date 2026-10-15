package com.helix.quant.entitlement;

import org.springframework.dao.DuplicateKeyException;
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
 * {@link TemplatePointsRepository} 的 JDBC 实现：模板发布费与克隆作者分账。
 *
 * <p>发布费按模板版本冻结/结算/退款，幂等键分别为 TEMPLATE_PUBLISH_HOLD:/SETTLE:/REFUND:；
 * 克隆分账在单事务内锁定付款方与作者两个账户（按 userId 排序加锁以防死锁），扣付款方、加作者，
 * 并写双向流水与 points_transfer_transactions/template_clone_transactions。自克隆不产生资金变动，
 * 仅登记记录。所有账户更新走 version 乐观锁。</p>
 */
@Repository
public class JdbcTemplatePointsRepository implements TemplatePointsRepository {
    // 模板发布费冻结/结算/退款三类流水的幂等键前缀
    private static final String PUBLISH_HOLD_PREFIX = "TEMPLATE_PUBLISH_HOLD:";
    private static final String PUBLISH_SETTLE_PREFIX = "TEMPLATE_PUBLISH_SETTLE:";
    private static final String PUBLISH_REFUND_PREFIX = "TEMPLATE_PUBLISH_REFUND:";

    private final JdbcOperations jdbc;

    public JdbcTemplatePointsRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public TemplatePointsOperation holdPublishFee(String userId, String templateVersionId, BigDecimal amount) {
        // 锁定账户，串行化同一账户的并发变更
        List<AccountRow> accounts = lockAccount(userId);
        if (accounts.isEmpty()) {
            throw new PointsInsufficientException(amount, BigDecimal.ZERO);
        }
        AccountRow account = accounts.get(0);
        int frozenRounds = publishRound(account.id(), templateVersionId);
        // 幂等：当前这一轮还冻着（没被退款/结算关掉）就回放，不重复扣费。
        // 作者「提交 → 撤回 → 再提交」时这一轮已被退款关掉，会往下走开新一轮。
        if (frozenRounds > 0 && roundIsOpen(account.id(), templateVersionId, frozenRounds)) {
            String openKey = publishKey(PUBLISH_HOLD_PREFIX, templateVersionId, frozenRounds);
            return findPublishOperation(account.id(), templateVersionId, "HOLD", openKey)
                    .orElseThrow(() -> new TemplatePointsException("模板发布费冻结记录缺失"));
        }
        int round = frozenRounds + 1;
        String key = publishKey(PUBLISH_HOLD_PREFIX, templateVersionId, round);
        if (account.available().compareTo(amount) < 0) {
            throw new PointsInsufficientException(amount, account.available());
        }
        BigDecimal availableAfter = account.available().subtract(amount);
        BigDecimal heldAfter = account.held().add(amount);
        updateAccount(account, availableAfter, heldAfter);
        insertLedger(publishLedgerId("ple_template_hold_", templateVersionId, round), account.id(), "HOLD", amount,
                availableAfter, amount.negate(), amount, "TEMPLATE_VERSION", templateVersionId, key);
        return new TemplatePointsOperation("tpl_hold_" + templateVersionId + roundSuffix(round), templateVersionId,
                "HOLD", amount, key, availableAfter, null, OffsetDateTime.now());
    }

    @Override
    @Transactional
    public TemplatePointsOperation settlePublishFee(String userId, String templateVersionId) {
        List<AccountRow> accounts = lockAccount(userId);
        if (accounts.isEmpty()) throw new TemplatePointsException("积分账户不存在");
        AccountRow account = accounts.get(0);
        int round = publishRound(account.id(), templateVersionId);
        String key = publishKey(PUBLISH_SETTLE_PREFIX, templateVersionId, round);
        Optional<TemplatePointsOperation> existing = findPublishOperation(account.id(), templateVersionId,
                "SETTLE", key);
        if (existing.isPresent()) return existing.get();
        BigDecimal held = heldAmount(account.id(), templateVersionId);
        if (held.signum() <= 0) throw new TemplatePointsException("模板发布费未冻结");
        // 结算：冻结额转入消耗（available 不变），held 减少
        BigDecimal heldAfter = account.held().subtract(held);
        updateAccount(account, account.available(), heldAfter);
        insertLedger(publishLedgerId("ple_template_settle_", templateVersionId, round), account.id(), "SETTLE", held,
                account.available(), BigDecimal.ZERO, held.negate(), "TEMPLATE_VERSION", templateVersionId, key);
        return new TemplatePointsOperation("tpl_settle_" + templateVersionId + roundSuffix(round), templateVersionId,
                "SETTLE", held, key, account.available(), null, OffsetDateTime.now());
    }

    @Override
    @Transactional
    public TemplatePointsOperation refundPublishFee(String userId, String templateVersionId, String reason) {
        List<AccountRow> accounts = lockAccount(userId);
        if (accounts.isEmpty()) throw new TemplatePointsException("积分账户不存在");
        AccountRow account = accounts.get(0);
        int round = publishRound(account.id(), templateVersionId);
        String key = publishKey(PUBLISH_REFUND_PREFIX, templateVersionId, round);
        Optional<TemplatePointsOperation> existing = findPublishOperation(account.id(), templateVersionId,
                "REFUND", key);
        if (existing.isPresent()) return existing.get();
        BigDecimal held = heldAmount(account.id(), templateVersionId);
        if (held.signum() <= 0) throw new TemplatePointsException("模板发布费未冻结");
        // 退款：冻结额退回可用余额，held 减少
        BigDecimal availableAfter = account.available().add(held);
        BigDecimal heldAfter = account.held().subtract(held);
        updateAccount(account, availableAfter, heldAfter);
        insertLedger(publishLedgerId("ple_template_refund_", templateVersionId, round), account.id(), "REFUND",
                held.negate(), availableAfter, held, held.negate(), "TEMPLATE_VERSION", templateVersionId, key);
        return new TemplatePointsOperation("tpl_refund_" + templateVersionId + roundSuffix(round), templateVersionId,
                "REFUND", held, key, availableAfter, null, OffsetDateTime.now());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TemplatePointsOperation> findTransferByIdempotency(String idempotencyKey) {
        // 同时覆盖普通转账与自克隆两类记录，自克隆以 SELF_CLONE 状态对外呈现
        return jdbc.query("SELECT id, template_version_id, status, amount, idempotency_key, created_at "
                        + "FROM (SELECT id, template_version_id, status, amount, idempotency_key, created_at "
                        + "      FROM points_transfer_transactions WHERE idempotency_key = ? "
                        + "      UNION ALL "
                        + "      SELECT id, template_version_id, CASE WHEN self_clone THEN 'SELF_CLONE' ELSE status END, "
                        + "             price_points, idempotency_key, created_at "
                        + "      FROM template_clone_transactions WHERE idempotency_key = ?) transfers LIMIT 1",
                (rs, rowNum) -> new TemplatePointsOperation(rs.getString("id"),
                        rs.getString("template_version_id"), rs.getString("status"), rs.getBigDecimal("amount"),
                        rs.getString("idempotency_key"), null, null,
                        rs.getObject("created_at", OffsetDateTime.class)), idempotencyKey, idempotencyKey)
                .stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> findCloneStrategyByIdempotency(String idempotencyKey) {
        // 仅返回已完成的克隆记录，用于幂等回放派生策略 ID
        return jdbc.query("SELECT derived_strategy_id FROM template_clone_transactions "
                        + "WHERE idempotency_key = ? AND status = 'completed' AND derived_strategy_id IS NOT NULL",
                (rs, rowNum) -> rs.getString("derived_strategy_id"), idempotencyKey)
                .stream().findFirst();
    }

    @Override
    @Transactional
    public TemplatePointsOperation transferClonePoints(String cloneUserId, String authorUserId,
                                                        String templateVersionId, String strategyId,
                                                        BigDecimal amount, String idempotencyKey) {
        // 幂等：命中既有转账即回放
        Optional<TemplatePointsOperation> existing = findTransferByIdempotency(idempotencyKey);
        if (existing.isPresent()) return existing.get();
        // 按 userId 排序后统一加锁，避免与并发分账互相死锁
        List<String> userIds = List.of(cloneUserId, authorUserId).stream().distinct().sorted().toList();
        List<AccountRow> locked = new ArrayList<>();
        for (String userId : userIds) locked.add(lockAccount(userId).stream()
                .findFirst().orElseThrow(() -> new TemplatePointsException("积分账户不存在")));
        AccountRow payer = locked.stream().filter(account -> account.userId().equals(cloneUserId)).findFirst().orElseThrow();
        AccountRow author = locked.stream().filter(account -> account.userId().equals(authorUserId)).findFirst().orElseThrow();
        if (payer.available().compareTo(amount) < 0) {
            throw new PointsInsufficientException(amount, payer.available());
        }
        // 付款方扣减、作者增加，两边都走乐观锁
        BigDecimal payerAfter = payer.available().subtract(amount);
        BigDecimal authorAfter = author.available().add(amount);
        updateAvailable(payer, payerAfter);
        updateAvailable(author, authorAfter);
        String transferId = Ids.generate("ptx_");
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("INSERT INTO points_transfer_transactions "
                        + "(id, from_account_id, to_account_id, template_version_id, derived_strategy_id, amount, idempotency_key, status, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'completed', ?)",
                transferId, payer.id(), author.id(), templateVersionId, strategyId, amount, idempotencyKey, now);
        insertLedger("ple_transfer_out_" + transferId, payer.id(), "TRANSFER_OUT", amount.negate(), payerAfter,
                amount.negate(), BigDecimal.ZERO, "TEMPLATE_CLONE", transferId, "TRANSFER_OUT:" + idempotencyKey);
        insertLedger("ple_transfer_in_" + transferId, author.id(), "TRANSFER_IN", amount, authorAfter,
                amount, BigDecimal.ZERO, "TEMPLATE_CLONE", transferId, "TRANSFER_IN:" + idempotencyKey);
        jdbc.update("INSERT INTO template_clone_transactions "
                        + "(id, template_version_id, clone_user_id, author_user_id, price_points, self_clone, derived_strategy_id, idempotency_key, transfer_transaction_id, status, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, FALSE, ?, ?, ?, 'completed', ?)",
                "tclone_" + transferId, templateVersionId, cloneUserId, authorUserId, amount, strategyId,
                idempotencyKey, transferId, now);
        return new TemplatePointsOperation(transferId, templateVersionId, "TRANSFERRED", amount, idempotencyKey,
                payerAfter, authorAfter, now);
    }

    @Override
    @Transactional
    public TemplatePointsOperation recordSelfClone(String userId, String templateVersionId,
                                                    String strategyId, String idempotencyKey) {
        // 自克隆不产生资金变动，仅登记一条完成记录用于幂等
        Optional<TemplatePointsOperation> existing = findTransferByIdempotency(idempotencyKey);
        if (existing.isPresent()) return existing.get();
        OffsetDateTime now = OffsetDateTime.now();
        String id = Ids.generate("tclone_self_");
        jdbc.update("INSERT INTO template_clone_transactions "
                        + "(id, template_version_id, clone_user_id, author_user_id, price_points, self_clone, derived_strategy_id, idempotency_key, status, created_at) "
                        + "VALUES (?, ?, ?, ?, 0, TRUE, ?, ?, 'completed', ?)",
                id, templateVersionId, userId, userId, strategyId, idempotencyKey, now);
        return new TemplatePointsOperation(id, templateVersionId, "SELF_CLONE", BigDecimal.ZERO, idempotencyKey,
                null, null, now);
    }

    /** 查发布费的指定动作流水（HOLD/SETTLE/REFUND），用于幂等判定；金额取绝对值。 */
    private Optional<TemplatePointsOperation> findPublishOperation(String accountId, String versionId,
                                                                     String status, String key) {
        return jdbc.query("SELECT id, amount, created_at FROM points_ledger_entries WHERE account_id = ? "
                        + "AND source_type = 'TEMPLATE_VERSION' AND source_id = ? AND entry_type = ? "
                        + "AND idempotency_key = ?",
                (rs, rowNum) -> new TemplatePointsOperation(rs.getString("id"), versionId, status,
                        rs.getBigDecimal("amount").abs(), key, null, null,
                        rs.getObject("created_at", OffsetDateTime.class)), accountId, versionId, status, key)
                .stream().findFirst();
    }

    /**
     * 该版本已经冻结过几轮发布费（= HOLD 流水条数），0 表示从未提交过。
     *
     * <p>发布费的幂等键与流水主键都按「版本 + 轮次」生成：作者可以「提交 → 撤回 → 再提交」，
     * 只用版本做键的话第二次提交会命中第一轮的冻结流水被当成重复请求回放，钱根本没冻上，
     * 等审核通过结算时就会把账户的冻结额减成负数。轮次取 HOLD 条数即可——同一时刻至多一轮是开着的。</p>
     */
    private int publishRound(String accountId, String versionId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM points_ledger_entries WHERE account_id = ? "
                        + "AND source_type = 'TEMPLATE_VERSION' AND source_id = ? AND entry_type = 'HOLD'",
                Integer.class, accountId, versionId);
        return count == null ? 0 : count;
    }

    /** 第 {@code round} 轮是否还冻着，即同轮的结算/退款流水都还没写。 */
    private boolean roundIsOpen(String accountId, String versionId, int round) {
        Integer closed = jdbc.queryForObject("SELECT COUNT(*) FROM points_ledger_entries WHERE account_id = ? "
                        + "AND source_type = 'TEMPLATE_VERSION' AND source_id = ? AND entry_type IN ('SETTLE', 'REFUND') "
                        + "AND idempotency_key IN (?, ?)",
                Integer.class, accountId, versionId,
                publishKey(PUBLISH_SETTLE_PREFIX, versionId, round), publishKey(PUBLISH_REFUND_PREFIX, versionId, round));
        return closed == null || closed == 0;
    }

    /** 发布费幂等键。第 1 轮不加后缀，保持与历史流水完全一致。 */
    private static String publishKey(String prefix, String versionId, int round) {
        return prefix + versionId + roundSuffix(round);
    }

    /** 发布费流水主键，同样只在第 2 轮起带轮次后缀。 */
    private static String publishLedgerId(String prefix, String versionId, int round) {
        return prefix + versionId + (round > 1 ? "_" + round : "");
    }

    /** 第 1 轮（含从未冻结）不加后缀，避免与历史数据对不上。 */
    private static String roundSuffix(int round) {
        return round > 1 ? ":" + round : "";
    }

    /** 取该模板版本最近一条 HOLD 流水金额，即本轮冻结额；无则 0。 */
    private BigDecimal heldAmount(String accountId, String versionId) {
        return jdbc.query("SELECT amount FROM points_ledger_entries WHERE account_id = ? "
                        + "AND source_type = 'TEMPLATE_VERSION' AND source_id = ? AND entry_type = 'HOLD' "
                        + "ORDER BY created_at DESC LIMIT 1",
                (rs, rowNum) -> rs.getBigDecimal("amount"), accountId, versionId)
                .stream().findFirst().orElse(BigDecimal.ZERO);
    }

    /** 按 userId 加锁查询账户。 */
    private List<AccountRow> lockAccount(String userId) {
        return jdbc.query("SELECT id, user_id, available_balance, held_balance, version FROM points_accounts "
                        + "WHERE user_id = ? FOR UPDATE", this::mapAccount, userId);
    }

    /** 以 version 乐观锁更新可用与冻结余额；版本不匹配抛异常提示重试。 */
    private void updateAccount(AccountRow account, BigDecimal available, BigDecimal held) {
        int updated = jdbc.update("UPDATE points_accounts SET available_balance = ?, held_balance = ?, "
                        + "version = version + 1, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                available, held, account.id(), account.version());
        if (updated != 1) throw new IllegalStateException("积分账户版本冲突，请重试");
    }

    /** 仅更新可用余额（冻结额保持不变）。 */
    private void updateAvailable(AccountRow account, BigDecimal available) {
        updateAccount(account, available, account.held());
    }

    /** 写一条模板来源的积分流水；幂等键冲突（DuplicateKey）转成可重试异常。 */
    private void insertLedger(String id, String accountId, String type, BigDecimal amount, BigDecimal balanceAfter,
                               BigDecimal availableDelta, BigDecimal heldDelta, String sourceType, String sourceId,
                               String key) {
        try {
            jdbc.update("INSERT INTO points_ledger_entries "
                            + "(id, account_id, entry_type, amount, balance_after, available_delta, held_delta, source_type, source_id, idempotency_key, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
                    id, accountId, type, amount, balanceAfter, availableDelta, heldDelta, sourceType, sourceId, key);
        } catch (DuplicateKeyException exception) {
            throw new IllegalStateException("模板积分流水幂等冲突，请重试", exception);
        }
    }

    /** 映射积分账户行（含 version 乐观锁字段）。 */
    private AccountRow mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new AccountRow(rs.getString("id"), rs.getString("user_id"),
                rs.getBigDecimal("available_balance"), rs.getBigDecimal("held_balance"), rs.getLong("version"));
    }

    /** 账户快照：available 可用余额、held 冻结余额、version 乐观锁版本号。 */
    private record AccountRow(String id, String userId, BigDecimal available, BigDecimal held, long version) { }
}
