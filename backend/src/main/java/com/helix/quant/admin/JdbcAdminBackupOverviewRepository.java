package com.helix.quant.admin;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * 备份状态总览的 JDBC 实现。
 *
 * <p>涉及表：{@code backup_policies}（策略，取 id='default'）、{@code backup_snapshots}（备份快照）、
 * {@code backup_storage_checks}（存储检查）、{@code backup_recovery_drills}（恢复演练）、
 * {@code backup_operational_alerts}（active 告警）。数据访问异常统一转
 * {@link AdminBackupOverviewUnavailableException}。
 */
@Repository
public class JdbcAdminBackupOverviewRepository implements AdminBackupOverviewRepository {
    private final JdbcOperations jdbc;

    public JdbcAdminBackupOverviewRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /** 加载备份状态投影；策略/存储/演练/备份缺失时相应字段为 null（备份列表为空则 latestBackup 为 null）。 */
    @Override
    public Projection load(OffsetDateTime now) {
        try {
            Map<String, Object> policy = first(jdbc.queryForList(
                    "SELECT rpo_minutes, rto_minutes, retention_days, owner_team, owner_contact "
                            + "FROM backup_policies WHERE id = 'default'"));
            List<Map<String, Object>> backupRows = jdbc.queryForList(
                    "SELECT id, completed_at, status, size_bytes, checksum_status, storage "
                            + "FROM backup_snapshots ORDER BY completed_at DESC NULLS LAST, id DESC LIMIT 20");
            Map<String, Object> storage = first(jdbc.queryForList(
                    "SELECT status, checked_at, used_bytes, available_bytes, message "
                            + "FROM backup_storage_checks ORDER BY checked_at DESC LIMIT 1"));
            Map<String, Object> drill = first(jdbc.queryForList(
                    "SELECT id, completed_at, status, rto_minutes, message "
                            + "FROM backup_recovery_drills ORDER BY completed_at DESC NULLS LAST, id DESC LIMIT 1"));
            List<Map<String, Object>> alertRows = jdbc.queryForList(
                    "SELECT code, severity, title, description, source, recommended_action "
                            + "FROM backup_operational_alerts WHERE active = TRUE "
                            + "ORDER BY created_at DESC, code ASC LIMIT 20");

            List<BackupRow> backups = backupRows.stream().map(this::backup).toList();
            return new Projection(
                    integer(policy, "rpo_minutes"), integer(policy, "rto_minutes"), integer(policy, "retention_days"),
                    backups.isEmpty() ? null : backups.get(0), backups,
                    storage.isEmpty() ? null : storage(storage),
                    drill.isEmpty() ? null : drill(drill),
                    alertRows.stream().map(this::alert).toList(),
                    string(policy, "owner_team"), string(policy, "owner_contact"));
        } catch (DataAccessException exception) {
            throw new AdminBackupOverviewUnavailableException(exception);
        }
    }

    private BackupRow backup(Map<String, Object> row) {
        return new BackupRow(string(row, "id"), dateTime(row, "completed_at"), string(row, "status"),
                longValue(row, "size_bytes"), string(row, "checksum_status"), string(row, "storage"));
    }

    private StorageRow storage(Map<String, Object> row) {
        return new StorageRow(string(row, "status"), dateTime(row, "checked_at"), longValue(row, "used_bytes"),
                longValue(row, "available_bytes"), string(row, "message"));
    }

    private RecoveryDrillRow drill(Map<String, Object> row) {
        Integer rto = row.get("rto_minutes") instanceof Number number ? number.intValue() : null;
        return new RecoveryDrillRow(string(row, "id"), dateTime(row, "completed_at"), string(row, "status"), rto,
                string(row, "message"));
    }

    private AdminBackupOverviewRepository.AlertRow alert(Map<String, Object> row) {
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

    /** 时间列归一化：兼容 OffsetDateTime/Timestamp/Date/字符串四种驱动返回类型。 */
    private OffsetDateTime dateTime(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value instanceof OffsetDateTime dateTime) return dateTime;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant().atOffset(ZoneOffset.UTC);
        if (value instanceof java.sql.Date date) return date.toLocalDate().atStartOfDay().atOffset(ZoneOffset.UTC);
        return value == null ? null : OffsetDateTime.parse(String.valueOf(value));
    }
}
