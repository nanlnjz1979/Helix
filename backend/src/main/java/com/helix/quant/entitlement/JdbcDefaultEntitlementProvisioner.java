package com.helix.quant.entitlement;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class JdbcDefaultEntitlementProvisioner implements DefaultEntitlementProvisioner {
    private static final BigDecimal INITIAL_POINTS = new BigDecimal("300.0000");
    private static final String DEFAULT_CATEGORY_CODE = "STRATEGY_USER";

    private final JdbcOperations jdbc;

    public JdbcDefaultEntitlementProvisioner(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void provision(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("用户 ID 不能为空");
        }

        String categoryId = jdbc.queryForObject(
                "SELECT id FROM member_categories " +
                        "WHERE code = ? AND status = 'active' AND policy_version_id IS NOT NULL",
                String.class, DEFAULT_CATEGORY_CODE);
        if (categoryId == null || categoryId.isBlank()) {
            throw new IllegalStateException("默认人员类别尚未初始化");
        }

        jdbc.update(
                "INSERT INTO user_member_categories " +
                        "(user_id, category_id, assigned_at, assigned_by, effective_at) " +
                        "VALUES (?, ?, CURRENT_TIMESTAMP, 'system', CURRENT_TIMESTAMP) " +
                        "ON CONFLICT (user_id) DO NOTHING",
                userId, categoryId);

        int accountInserted = jdbc.update(
                "INSERT INTO points_accounts " +
                        "(id, user_id, currency_code, available_balance, held_balance, expired_balance) " +
                        "VALUES (?, ?, 'POINT', ?, 0, 0) " +
                        "ON CONFLICT (user_id) DO NOTHING",
                "pts_" + userId, userId, INITIAL_POINTS);
        if (accountInserted == 1) {
            jdbc.update(
                    "INSERT INTO points_ledger_entries " +
                            "(id, account_id, entry_type, amount, balance_after, available_delta, held_delta, " +
                            "source_type, source_id, idempotency_key, created_by, created_at) " +
                            "SELECT ?, id, 'GRANT', ?, ?, ?, 0, 'SYSTEM', ?, ?, 'system', CURRENT_TIMESTAMP " +
                            "FROM points_accounts WHERE user_id = ? " +
                            "ON CONFLICT (account_id, idempotency_key) DO NOTHING",
                    "ple_initial_" + userId, INITIAL_POINTS, INITIAL_POINTS,
                    INITIAL_POINTS, "initial-strategy-user", "INITIAL_GRANT:" + userId, userId);
        }
    }
}
