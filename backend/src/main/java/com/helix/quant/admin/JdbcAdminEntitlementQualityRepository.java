package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

/**
 * 授权质量总览的 JDBC 实现。
 *
 * <p>涉及表：{@code member_categories}（人员类别）、{@code user_member_categories}（类别分配）、
 * {@code user_entitlement_overrides}（临时例外）、{@code users}。
 * 生效判定统一为：{@code effective_at <= now} 且（{@code expires_at} 为空或 {@code > now}）；
 * 数据访问异常统一转 {@link AdminEntitlementQualityUnavailableException}。
 */
@Repository
public class JdbcAdminEntitlementQualityRepository implements AdminEntitlementQualityRepository {
    private final JdbcOperations jdbc;

    public JdbcAdminEntitlementQualityRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /** 一次性加载全部授权质量聚合值；各计数语义见 {@link AdminEntitlementQualityRepository.Aggregates}。 */
    @Override
    public Aggregates load() {
        try {
            return new Aggregates(
                    count("SELECT COUNT(*) FROM member_categories WHERE status = 'active'"),
                    count("SELECT COUNT(*) FROM member_categories WHERE status = 'draft'"),
                    count("SELECT COUNT(*) FROM member_categories WHERE status = 'disabled'"),
                    count("SELECT COUNT(*) FROM member_categories WHERE status = 'active' AND policy_version_id IS NULL"),
                    count("SELECT COUNT(*) FROM user_member_categories umc "
                            + "JOIN member_categories mc ON mc.id = umc.category_id AND mc.status = 'active' "
                            + "WHERE umc.effective_at <= CURRENT_TIMESTAMP "
                            + "AND (umc.expires_at IS NULL OR umc.expires_at > CURRENT_TIMESTAMP)"),
                    count("SELECT COUNT(*) FROM user_entitlement_overrides WHERE starts_at <= CURRENT_TIMESTAMP "
                            + "AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)"),
                    count("SELECT COUNT(*) FROM user_entitlement_overrides WHERE expires_at > CURRENT_TIMESTAMP "
                            + "AND expires_at <= CURRENT_TIMESTAMP + INTERVAL '7 days'"),
                    count("SELECT COUNT(*) FROM user_member_categories WHERE expires_at IS NOT NULL "
                            + "AND expires_at <= CURRENT_TIMESTAMP"),
                    count("SELECT COUNT(*) FROM users u WHERE NOT EXISTS ("
                            + "SELECT 1 FROM user_member_categories umc "
                            + "JOIN member_categories mc ON mc.id = umc.category_id AND mc.status = 'active' "
                            + "WHERE umc.user_id = u.id AND umc.effective_at <= CURRENT_TIMESTAMP "
                            + "AND (umc.expires_at IS NULL OR umc.expires_at > CURRENT_TIMESTAMP))"));
        } catch (DataAccessException exception) {
            throw new AdminEntitlementQualityUnavailableException(exception);
        }
    }

    /** 单值计数查询；null 结果按 0 处理。 */
    private long count(String sql) {
        Number value = jdbc.queryForObject(sql, Number.class);
        return value == null ? 0L : value.longValue();
    }
}
