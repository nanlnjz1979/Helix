package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * 生命周期状态总览的 JDBC 实现。
 *
 * <p>涉及表：{@code lifecycle_policies}（策略，取 id='default'）、{@code lifecycle_cleanup_runs}（清理运行）、
 * {@code lifecycle_artifact_projections}（制品状态投影）、{@code lifecycle_operational_alerts}（active 告警）。
 * 数据访问异常统一转 {@link AdminLifecycleOverviewUnavailableException}。
 */
@Repository
public class JdbcAdminLifecycleOverviewRepository implements AdminLifecycleOverviewRepository {
    private final JdbcOperations jdbc;

    public JdbcAdminLifecycleOverviewRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /** 加载生命周期状态投影；清理运行缺失时为 null，制品汇总在无数据时各计数为 0。 */
    @Override
    public Projection load(OffsetDateTime now) {
        try {
            Map<String, Object> policy = first(jdbc.queryForList(
                    "SELECT result_retention_days, log_retention_days, report_retention_days, temp_retention_hours, "
                            + "owner_team, owner_contact FROM lifecycle_policies WHERE id = 'default'"));
            Map<String, Object> cleanup = first(jdbc.queryForList(
                    "SELECT id, started_at, completed_at, status, scanned_count, deleted_count, skipped_count, "
                            + "orphan_count, message FROM lifecycle_cleanup_runs "
                            + "ORDER BY started_at DESC, id DESC LIMIT 1"));
            Map<String, Object> summary = first(jdbc.queryForList(
                    "SELECT COUNT(*) FILTER (WHERE status = 'ACTIVE') AS active_count, "
                            + "COUNT(*) FILTER (WHERE status = 'ELIGIBLE') AS eligible_count, "
                            + "COUNT(*) FILTER (WHERE status = 'EXPIRED') AS expired_count, "
                            + "COUNT(*) FILTER (WHERE status = 'ORPHANED') AS orphan_count, "
                            + "COALESCE(SUM(size_bytes), 0) AS total_bytes "
                            + "FROM lifecycle_artifact_projections"));
            List<Map<String, Object>> artifacts = jdbc.queryForList(
                    "SELECT id, artifact_type, status, created_at, expires_at, size_bytes, run_id, reason "
                            + "FROM lifecycle_artifact_projections "
                            + "ORDER BY expires_at ASC NULLS LAST, created_at DESC, id DESC LIMIT 20");
            List<Map<String, Object>> alerts = jdbc.queryForList(
                    "SELECT code, severity, title, description, source, recommended_action "
                            + "FROM lifecycle_operational_alerts WHERE active = TRUE "
                            + "ORDER BY created_at DESC, code ASC LIMIT 20");

            return new Projection(
                    integer(policy, "result_retention_days"), integer(policy, "log_retention_days"),
                    integer(policy, "report_retention_days"), integer(policy, "temp_retention_hours"),
                    cleanup.isEmpty() ? null : cleanup(cleanup),
                    new SummaryRow(longValue(summary, "active_count"), longValue(summary, "eligible_count"),
                            longValue(summary, "expired_count"), longValue(summary, "orphan_count"),
                            longValue(summary, "total_bytes")),
                    artifacts.stream().map(this::artifact).toList(),
                    alerts.stream().map(this::alert).toList(),
                    string(policy, "owner_team"), string(policy, "owner_contact"));
        } catch (DataAccessException exception) {
            throw new AdminLifecycleOverviewUnavailableException(exception);
        }
    }

    private CleanupRunRow cleanup(Map<String, Object> row) {
        return new CleanupRunRow(string(row, "id"), dateTime(row, "started_at"), dateTime(row, "completed_at"),
                string(row, "status"), longValue(row, "scanned_count"), longValue(row, "deleted_count"),
                longValue(row, "skipped_count"), longValue(row, "orphan_count"), string(row, "message"));
    }

    private ArtifactRow artifact(Map<String, Object> row) {
        return new ArtifactRow(string(row, "id"), string(row, "artifact_type"), string(row, "status"),
                dateTime(row, "created_at"), dateTime(row, "expires_at"), longValue(row, "size_bytes"),
                string(row, "run_id"), string(row, "reason"));
    }

    private AlertRow alert(Map<String, Object> row) {
        return new AlertRow(string(row, "code"), string(row, "severity"), string(row, "title"),
                string(row, "description"), string(row, "source"), string(row, "recommended_action"));
    }

    private Map<String, Object> first(List<Map<String, Object>> rows) {
        return rows == null || rows.isEmpty() ? Map.of() : rows.get(0);
    }

    private int integer(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Number number ? number.intValue() : 0;
    }

    private long longValue(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private String string(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : String.valueOf(value);
    }

    /** 时间列归一化：兼容 OffsetDateTime/Timestamp/字符串三种驱动返回类型。 */
    private OffsetDateTime dateTime(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value instanceof OffsetDateTime dateTime) return dateTime;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant().atOffset(ZoneOffset.UTC);
        return value == null ? null : OffsetDateTime.parse(String.valueOf(value));
    }
}
