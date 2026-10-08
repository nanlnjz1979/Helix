package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 审计日志查询的 JDBC 实现；数据访问异常统一转 {@link AdminAuditLogUnavailableException}。 */
@Repository
public class JdbcAdminAuditLogRepository implements AdminAuditLogRepository {
    private final JdbcOperations jdbc;

    public JdbcAdminAuditLogRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 分页查询审计日志（按时间倒序）。total 用与列表相同的过滤条件计数，
     * 通过去掉末尾的 LIMIT 参数复用同一 args 列表。
     */
    @Override
    public AdminAuditLogPage find(int limit, String action, String resourceType) {
        StringBuilder sql = new StringBuilder("SELECT id, occurred_at, actor_id, action, resource_type, resource_id, "
                + "reason, outcome, trace_id, before_json::text AS before_summary, after_json::text AS after_summary "
                + "FROM audit_logs WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (action != null) {
            sql.append(" AND action = ?");
            args.add(action);
        }
        if (resourceType != null) {
            sql.append(" AND resource_type = ?");
            args.add(resourceType);
        }
        sql.append(" ORDER BY occurred_at DESC, id DESC LIMIT ?");
        args.add(limit);
        try {
            List<AdminAuditLogPage.Item> items = jdbc.query(sql.toString(), (rs, row) -> new AdminAuditLogPage.Item(
                    rs.getString("id"),
                    rs.getObject("occurred_at", OffsetDateTime.class),
                    rs.getString("actor_id"),
                    rs.getString("action"),
                    rs.getString("resource_type"),
                    rs.getString("resource_id"),
                    rs.getString("reason"),
                    rs.getString("outcome"),
                    rs.getString("trace_id"),
                    rs.getString("before_summary"),
                    rs.getString("after_summary")), args.toArray());
            Long total = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE 1 = 1"
                    + (action == null ? "" : " AND action = ?")
                    + (resourceType == null ? "" : " AND resource_type = ?"),
                    Long.class, args.subList(0, args.size() - 1).toArray());
            return new AdminAuditLogPage(OffsetDateTime.now(), total == null ? 0L : total, items);
        } catch (DataAccessException exception) {
            throw new AdminAuditLogUnavailableException(exception);
        }
    }
}
