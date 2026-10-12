package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 审计日志查询的 JDBC 实现；数据访问异常统一转 {@link AdminAuditLogUnavailableException}。 */
@Repository
public class JdbcAdminAuditLogRepository implements AdminAuditLogRepository {
    // users 与 audit_logs 都有 id 列，所有列必须带表别名限定，否则歧义
    private static final String COLUMNS = "a.id, a.occurred_at, a.actor_id, "
            + "COALESCE(NULLIF(btrim(u.username), ''), u.email) AS actor_name, "
            + "a.action, a.resource_type, a.resource_id, a.reason, a.outcome, a.trace_id, "
            + "a.before_json::text AS before_summary, a.after_json::text AS after_summary";

    // actor 可能已被删除（actor_id 无外键），用 LEFT JOIN 保留审计记录本身
    private static final String LIST_FROM = " FROM audit_logs a LEFT JOIN users u ON u.id = a.actor_id";

    private final JdbcOperations jdbc;

    public JdbcAdminAuditLogRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 分页查询审计日志（按时间倒序）。
     *
     * <p>列表与计数共用同一段 WHERE 与过滤参数，避免两处条件写歪导致 total 与 items 对不上。
     * 计数不需要 join users（过滤条件只涉及 audit_logs），所以走不带 join 的简版 FROM。</p>
     */
    @Override
    public AdminAuditLogPage find(int limit, int offset, String action, String resourceType,
                                  OffsetDateTime from, OffsetDateTime to) {
        List<Object> filterArgs = new ArrayList<>();
        String where = buildWhere(action, resourceType, from, to, filterArgs);

        List<Object> pageArgs = new ArrayList<>(filterArgs);
        pageArgs.add(limit);
        pageArgs.add(offset);

        try {
            List<AdminAuditLogPage.Item> items = jdbc.query(
                    "SELECT " + COLUMNS + LIST_FROM + where
                            + " ORDER BY a.occurred_at DESC, a.id DESC LIMIT ? OFFSET ?",
                    ROW_MAPPER, pageArgs.toArray());
            Long total = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs a" + where,
                    Long.class, filterArgs.toArray());
            return new AdminAuditLogPage(OffsetDateTime.now(), total == null ? 0L : total, items);
        } catch (DataAccessException exception) {
            throw new AdminAuditLogUnavailableException(exception);
        }
    }

    /** 按需拼接过滤条件，并把对应参数按顺序塞进 {@code args}。 */
    private static String buildWhere(String action, String resourceType, OffsetDateTime from, OffsetDateTime to,
                                     List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (action != null) {
            where.append(" AND a.action = ?");
            args.add(action);
        }
        if (resourceType != null) {
            where.append(" AND a.resource_type = ?");
            args.add(resourceType);
        }
        if (from != null) {
            where.append(" AND a.occurred_at >= ?");
            args.add(from);
        }
        if (to != null) {
            where.append(" AND a.occurred_at <= ?");
            args.add(to);
        }
        return where.toString();
    }

    private static final RowMapper<AdminAuditLogPage.Item> ROW_MAPPER = (rs, row) -> new AdminAuditLogPage.Item(
            rs.getString("id"),
            rs.getObject("occurred_at", OffsetDateTime.class),
            rs.getString("actor_id"),
            rs.getString("actor_name"),
            rs.getString("action"),
            rs.getString("resource_type"),
            rs.getString("resource_id"),
            rs.getString("reason"),
            rs.getString("outcome"),
            rs.getString("trace_id"),
            rs.getString("before_summary"),
            rs.getString("after_summary"));
}
