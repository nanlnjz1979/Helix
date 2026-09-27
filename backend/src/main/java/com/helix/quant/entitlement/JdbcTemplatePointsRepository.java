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
import java.util.UUID;

@Repository
public class JdbcTemplatePointsRepository implements TemplatePointsRepository {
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
        String key = PUBLISH_HOLD_PREFIX + templateVersionId;
        List<AccountRow> accounts = lockAccount(userId);
        if (accounts.isEmpty()) {
            throw new PointsInsufficientException(amount, BigDecimal.ZERO);
        }
        AccountRow account = accounts.get(0);
        Optional<TemplatePointsOperation> existing = findPublishOperation(account.id(), templateVersionId,
                "HOLD", key);
        if (existing.isPresent()) return existing.get();
        if (account.available().compareTo(amount) < 0) {
            throw new PointsInsufficientException(amount, account.available());
        }
        BigDecimal availableAfter = account.available().subtract(amount);
        BigDecimal heldAfter = account.held().add(amount);
        updateAccount(account, availableAfter, heldAfter);
        insertLedger("ple_template_hold_" + templateVersionId, account.id(), "HOLD", amount,
                availableAfter, amount.negate(), amount, "TEMPLATE_VERSION", templateVersionId, key);
        return new TemplatePointsOperation("tpl_hold_" + templateVersionId, templateVersionId, "HOLD", amount,
                key, availableAfter, null, OffsetDateTime.now());
    }

    @Override
    @Transactional
    public TemplatePointsOperation settlePublishFee(String userId, String templateVersionId) {
        String key = PUBLISH_SETTLE_PREFIX + templateVersionId;
        List<AccountRow> accounts = lockAccount(userId);
        if (accounts.isEmpty()) throw new TemplatePointsException("积分账户不存在");
        AccountRow account = accounts.get(0);
        Optional<TemplatePointsOperation> existing = findPublishOperation(account.id(), templateVersionId,
                "SETTLE", key);
        if (existing.isPresent()) return existing.get();
        BigDecimal held = heldAmount(account.id(), templateVersionId);
        if (held.signum() <= 0) throw new TemplatePointsException("模板发布费未冻结");
        BigDecimal heldAfter = account.held().subtract(held);
        updateAccount(account, account.available(), heldAfter);
        insertLedger("ple_template_settle_" + templateVersionId, account.id(), "SETTLE", held,
                account.available(), BigDecimal.ZERO, held.negate(), "TEMPLATE_VERSION", templateVersionId, key);
        return new TemplatePointsOperation("tpl_settle_" + templateVersionId, templateVersionId, "SETTLE", held,
                key, account.available(), null, OffsetDateTime.now());
    }

    @Override
    @Transactional
    public TemplatePointsOperation refundPublishFee(String userId, String templateVersionId, String reason) {
        String key = PUBLISH_REFUND_PREFIX + templateVersionId;
        List<AccountRow> accounts = lockAccount(userId);
        if (accounts.isEmpty()) throw new TemplatePointsException("积分账户不存在");
        AccountRow account = accounts.get(0);
        Optional<TemplatePointsOperation> existing = findPublishOperation(account.id(), templateVersionId,
                "REFUND", key);
        if (existing.isPresent()) return existing.get();
        BigDecimal held = heldAmount(account.id(), templateVersionId);
        if (held.signum() <= 0) throw new TemplatePointsException("模板发布费未冻结");
        BigDecimal availableAfter = account.available().add(held);
        BigDecimal heldAfter = account.held().subtract(held);
        updateAccount(account, availableAfter, heldAfter);
        insertLedger("ple_template_refund_" + templateVersionId, account.id(), "REFUND", held.negate(),
                availableAfter, held, held.negate(), "TEMPLATE_VERSION", templateVersionId, key);
        return new TemplatePointsOperation("tpl_refund_" + templateVersionId, templateVersionId, "REFUND", held,
                key, availableAfter, null, OffsetDateTime.now());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TemplatePointsOperation> findTransferByIdempotency(String idempotencyKey) {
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
        Optional<TemplatePointsOperation> existing = findTransferByIdempotency(idempotencyKey);
        if (existing.isPresent()) return existing.get();
        List<String> userIds = List.of(cloneUserId, authorUserId).stream().distinct().sorted().toList();
        List<AccountRow> locked = new ArrayList<>();
        for (String userId : userIds) locked.add(lockAccount(userId).stream()
                .findFirst().orElseThrow(() -> new TemplatePointsException("积分账户不存在")));
        AccountRow payer = locked.stream().filter(account -> account.userId().equals(cloneUserId)).findFirst().orElseThrow();
        AccountRow author = locked.stream().filter(account -> account.userId().equals(authorUserId)).findFirst().orElseThrow();
        if (payer.available().compareTo(amount) < 0) {
            throw new PointsInsufficientException(amount, payer.available());
        }
        BigDecimal payerAfter = payer.available().subtract(amount);
        BigDecimal authorAfter = author.available().add(amount);
        updateAvailable(payer, payerAfter);
        updateAvailable(author, authorAfter);
        String transferId = "ptx_" + UUID.randomUUID().toString().replace("-", "");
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
        Optional<TemplatePointsOperation> existing = findTransferByIdempotency(idempotencyKey);
        if (existing.isPresent()) return existing.get();
        OffsetDateTime now = OffsetDateTime.now();
        String id = "tclone_self_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO template_clone_transactions "
                        + "(id, template_version_id, clone_user_id, author_user_id, price_points, self_clone, derived_strategy_id, idempotency_key, status, created_at) "
                        + "VALUES (?, ?, ?, ?, 0, TRUE, ?, ?, 'completed', ?)",
                id, templateVersionId, userId, userId, strategyId, idempotencyKey, now);
        return new TemplatePointsOperation(id, templateVersionId, "SELF_CLONE", BigDecimal.ZERO, idempotencyKey,
                null, null, now);
    }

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

    private BigDecimal heldAmount(String accountId, String versionId) {
        return jdbc.query("SELECT amount FROM points_ledger_entries WHERE account_id = ? "
                        + "AND source_type = 'TEMPLATE_VERSION' AND source_id = ? AND entry_type = 'HOLD' "
                        + "ORDER BY created_at DESC LIMIT 1",
                (rs, rowNum) -> rs.getBigDecimal("amount"), accountId, versionId)
                .stream().findFirst().orElse(BigDecimal.ZERO);
    }

    private List<AccountRow> lockAccount(String userId) {
        return jdbc.query("SELECT id, user_id, available_balance, held_balance, version FROM points_accounts "
                        + "WHERE user_id = ? FOR UPDATE", this::mapAccount, userId);
    }

    private void updateAccount(AccountRow account, BigDecimal available, BigDecimal held) {
        int updated = jdbc.update("UPDATE points_accounts SET available_balance = ?, held_balance = ?, "
                        + "version = version + 1, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                available, held, account.id(), account.version());
        if (updated != 1) throw new IllegalStateException("积分账户版本冲突，请重试");
    }

    private void updateAvailable(AccountRow account, BigDecimal available) {
        updateAccount(account, available, account.held());
    }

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

    private AccountRow mapAccount(ResultSet rs, int rowNum) throws SQLException {
        return new AccountRow(rs.getString("id"), rs.getString("user_id"),
                rs.getBigDecimal("available_balance"), rs.getBigDecimal("held_balance"), rs.getLong("version"));
    }

    private record AccountRow(String id, String userId, BigDecimal available, BigDecimal held, long version) { }
}
