package com.helix.quant.admin;

import com.helix.quant.strategy.PageInfo;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * 后台用户管理的 JDBC 持久化实现。
 *
 * <p>涉及表：{@code users}、{@code user_member_categories}/{@code member_categories}（角色=最新分配的人员类别 code）、
 * {@code user_mfa}、{@code sessions}、{@code devices}、{@code audit_logs}、{@code points_accounts}（可用/冻结积分）。
 * 用户列表采用游标分页（基于 created_at + id），避免大偏移量扫描。
 */
@Repository
public class JdbcAdminUserRepository implements AdminUserRepository {
    private final JdbcOperations jdbc;

    public JdbcAdminUserRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 游标分页查询用户。多取一条（pageSize+1）用于判断是否还有下一页；
     * 角色取该用户最近一次分配的人员类别 code；active_session_count 仅统计未撤销且未过期的会话。
     */
    @Override
    public AdminUserPage findPage(AdminUserQuery query) {
        Cursor cursor = query.cursor() == null ? null : Cursor.decode(query.cursor());
        StringBuilder sql = new StringBuilder("SELECT u.id, u.email, u.status, u.created_at, u.login_count, "
                + "(SELECT mc.code FROM user_member_categories umc JOIN member_categories mc ON mc.id = umc.category_id "
                + "WHERE umc.user_id = u.id ORDER BY umc.assigned_at DESC LIMIT 1) AS role, "
                + "(SELECT mc.name FROM user_member_categories umc JOIN member_categories mc ON mc.id = umc.category_id "
                + "WHERE umc.user_id = u.id ORDER BY umc.assigned_at DESC LIMIT 1) AS role_name, "
                + "EXISTS (SELECT 1 FROM user_mfa m WHERE m.user_id = u.id AND m.status = 'enabled') AS mfa_enabled, "
                + "COUNT(s.id) FILTER (WHERE s.revoked_at IS NULL AND s.expires_at > CURRENT_TIMESTAMP) AS active_session_count, "
                + "MAX(s.created_at) AS last_active_at, "
                + "MAX(pa.available_balance) AS points_available, MAX(pa.held_balance) AS points_held "
                + "FROM users u LEFT JOIN sessions s ON s.user_id = u.id "
                + "LEFT JOIN points_accounts pa ON pa.user_id = u.id WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        appendFilters(sql, args, query, cursor);
        sql.append(" GROUP BY u.id, u.email, u.status, u.created_at ORDER BY u.created_at DESC, u.id DESC LIMIT ?");
        args.add(query.pageSize() + 1);
        List<AdminUserSummary> rows = jdbc.query(sql.toString(), this::mapSummary, args.toArray());
        boolean hasNext = rows.size() > query.pageSize();
        List<AdminUserSummary> items = hasNext ? rows.subList(0, query.pageSize()) : rows;
        String next = hasNext && !items.isEmpty() ? Cursor.encode(items.get(items.size() - 1)) : null;
        return new AdminUserPage(items, new PageInfo(next, hasNext, query.pageSize(), items.size()));
    }

    /** 查询用户详情：汇总行 + 最近 20 台未撤销设备 + 最近 10 条用户审计。 */
    @Override
    public Optional<AdminUserDetail> findDetail(String userId) {
        List<AdminUserSummary> rows = jdbc.query("SELECT u.id, u.email, u.status, u.created_at, u.login_count, "
                        + "(SELECT mc.code FROM user_member_categories umc JOIN member_categories mc ON mc.id = umc.category_id "
                        + "WHERE umc.user_id = u.id ORDER BY umc.assigned_at DESC LIMIT 1) AS role, "
                        + "(SELECT mc.name FROM user_member_categories umc JOIN member_categories mc ON mc.id = umc.category_id "
                        + "WHERE umc.user_id = u.id ORDER BY umc.assigned_at DESC LIMIT 1) AS role_name, "
                        + "EXISTS (SELECT 1 FROM user_mfa m WHERE m.user_id = u.id AND m.status = 'enabled') AS mfa_enabled, "
                        + "(SELECT COUNT(*) FROM sessions s WHERE s.user_id = u.id AND s.revoked_at IS NULL "
                        + "AND s.expires_at > CURRENT_TIMESTAMP) AS active_session_count, "
                        + "(SELECT MAX(s.created_at) FROM sessions s WHERE s.user_id = u.id) AS last_active_at, "
                        + "(SELECT pa.available_balance FROM points_accounts pa WHERE pa.user_id = u.id) AS points_available, "
                        + "(SELECT pa.held_balance FROM points_accounts pa WHERE pa.user_id = u.id) AS points_held "
                        + "FROM users u WHERE u.id = ?", this::mapSummary, userId);
        if (rows.isEmpty()) return Optional.empty();
        AdminUserSummary summary = rows.get(0);
        List<AdminUserDeviceSummary> devices = jdbc.query("SELECT id, platform, app_version, registered_at, updated_at "
                        + "FROM devices WHERE user_id = ? AND revoked_at IS NULL ORDER BY updated_at DESC, id LIMIT 20",
                this::mapDevice, userId);
        List<AdminUserAuditSummary> audits = jdbc.query("SELECT action, outcome, occurred_at, reason FROM audit_logs "
                        + "WHERE resource_type = 'user' AND resource_id = ? ORDER BY occurred_at DESC, id DESC LIMIT 10",
                this::mapAudit, userId);
        return Optional.of(new AdminUserDetail(summary.id(), summary.email(), summary.status(), summary.role(),
                summary.roleName(), summary.mfaEnabled(), summary.activeSessionCount(), summary.loginCount(),
                summary.createdAt(),
                summary.lastActiveAt(), summary.pointsAvailable(), summary.pointsHeld(), devices, audits));
    }

    /** 统计处于 active 状态的管理员数量（角色 code 为 ADMIN），用于"最后一个管理员"保护。 */
    @Override
    public int countActiveAdmins() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users u "
                + "JOIN user_member_categories umc ON umc.user_id = u.id "
                + "JOIN member_categories mc ON mc.id = umc.category_id "
                + "WHERE u.status = 'active' AND mc.code = 'ADMIN'", Integer.class);
        return count == null ? 0 : count;
    }

    /** 更新用户状态；返回受影响行数（0 表示用户不存在）。 */
    @Override
    public int updateStatus(String userId, String status) {
        return jdbc.update("UPDATE users SET status = ? WHERE id = ?", status, userId);
    }

    /** 撤销用户所有未撤销且未过期的会话，记录撤销原因；返回受影响行数。 */
    @Override
    public int revokeActiveSessions(String userId, String reason) {
        return jdbc.update("UPDATE sessions SET revoked_at = CURRENT_TIMESTAMP, revoked_reason = ? "
                + "WHERE user_id = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP", reason, userId);
    }

    /**
     * 重置 MFA：删除恢复码与 MFA 绑定，并撤销该用户活跃会话（强制重新认证）。
     * 注意：会话撤销原因固定写入 {@code admin_mfa_reset}，入参 {@code reason} 未参与 SQL。
     * 返回被撤销的会话数。
     */
    @Override
    public int resetMfa(String userId, String reason) {
        jdbc.update("DELETE FROM mfa_recovery_codes WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM user_mfa WHERE user_id = ?", userId);
        return jdbc.update("UPDATE sessions SET revoked_at = CURRENT_TIMESTAMP, revoked_reason = ? "
                + "WHERE user_id = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP",
                "admin_mfa_reset", userId);
    }

    /**
     * 追加过滤条件：q（email/id 模糊，大小写不敏感）、status、role（按人员类别 code 存在性）、
     * mfa（enabled 或非 enabled）与游标（created_at+id 的降序键）。
     */
    private static void appendFilters(StringBuilder sql, List<Object> args, AdminUserQuery query, Cursor cursor) {
        if (query.q() != null) {
            sql.append(" AND (LOWER(u.email) LIKE ? OR LOWER(u.id) LIKE ?)");
            String value = "%" + query.q().toLowerCase(java.util.Locale.ROOT) + "%";
            args.add(value);
            args.add(value);
        }
        if (query.status() != null) {
            sql.append(" AND u.status = ?");
            args.add(query.status());
        }
        if (query.role() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM user_member_categories umc2 "
                    + "JOIN member_categories mc2 ON mc2.id = umc2.category_id "
                    + "WHERE umc2.user_id = u.id AND mc2.code = ?)");
            args.add(query.role());
        }
        if (query.mfa() != null) {
            if ("enabled".equals(query.mfa())) {
                sql.append(" AND EXISTS (SELECT 1 FROM user_mfa m2 WHERE m2.user_id = u.id AND m2.status = ?)");
                args.add("enabled");
            } else {
                sql.append(" AND (NOT EXISTS (SELECT 1 FROM user_mfa m2 "
                        + "WHERE m2.user_id = u.id AND m2.status = 'enabled'))");
            }
        }
        if (cursor != null) {
            sql.append(" AND (u.created_at < ? OR (u.created_at = ? AND u.id < ?))");
            args.add(cursor.createdAt());
            args.add(cursor.createdAt());
            args.add(cursor.id());
        }
    }

    private AdminUserSummary mapSummary(ResultSet rs, int rowNum) throws SQLException {
        return new AdminUserSummary(rs.getString("id"), rs.getString("email"), rs.getString("status"),
                rs.getString("role"), rs.getString("role_name"), rs.getBoolean("mfa_enabled"),
                rs.getLong("active_session_count"), rs.getLong("login_count"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("last_active_at", OffsetDateTime.class),
                rs.getBigDecimal("points_available"), rs.getBigDecimal("points_held"));
    }

    private AdminUserDeviceSummary mapDevice(ResultSet rs, int rowNum) throws SQLException {
        return new AdminUserDeviceSummary(rs.getString("id"), rs.getString("platform"),
                rs.getString("app_version"), rs.getObject("registered_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }

    private AdminUserAuditSummary mapAudit(ResultSet rs, int rowNum) throws SQLException {
        return new AdminUserAuditSummary(rs.getString("action"), rs.getString("outcome"),
                rs.getObject("occurred_at", OffsetDateTime.class), rs.getString("reason"));
    }

    /**
     * 游标：编码为 {@code base64url(created_at|id)}，对应列表的降序排序键。
     * 解码失败（非法 base64、缺少分隔符或时间不可解析）统一抛校验异常。
     */
    private record Cursor(OffsetDateTime createdAt, String id) {
        static String encode(AdminUserSummary user) {
            String value = user.createdAt() + "|" + user.id();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                int split = decoded.indexOf('|');
                if (split <= 0 || split == decoded.length() - 1) throw new IllegalArgumentException();
                return new Cursor(OffsetDateTime.parse(decoded.substring(0, split)), decoded.substring(split + 1));
            } catch (RuntimeException exception) {
                throw new AdminUserValidationException("用户分页 cursor 不合法");
            }
        }
    }
}
