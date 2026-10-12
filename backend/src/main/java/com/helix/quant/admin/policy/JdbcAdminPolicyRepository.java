package com.helix.quant.admin.policy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.system.Ids;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 管理策略当前值与版本历史的 JDBC 实现。
 *
 * <p>当前值仍存在各自的业务表（{@code backup_policies} / {@code lifecycle_policies}），
 * 这样备份保留期清理等既有读取路径完全不受影响；版本历史统一落在 {@code admin_policy_versions}，
 * 每次修改把整份策略快照以 jsonb 存一条。</p>
 */
@Repository
public class JdbcAdminPolicyRepository implements AdminPolicyRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcAdminPolicyRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** 读取当前生效值；行缺失时返回空表。字段顺序固定，便于前端表单稳定渲染。 */
    @Override
    public Map<String, Object> loadCurrent(AdminPolicyKind kind) {
        return switch (kind) {
            case BACKUP -> jdbc.query("SELECT rpo_minutes, rto_minutes, retention_days, owner_team, owner_contact "
                    + "FROM backup_policies WHERE id = 'default'", rs -> {
                Map<String, Object> values = new LinkedHashMap<>();
                if (rs.next()) {
                    values.put("rpoMinutes", rs.getInt("rpo_minutes"));
                    values.put("rtoMinutes", rs.getInt("rto_minutes"));
                    values.put("retentionDays", rs.getInt("retention_days"));
                    values.put("ownerTeam", rs.getString("owner_team"));
                    values.put("ownerContact", rs.getString("owner_contact"));
                }
                return values;
            });
            case LIFECYCLE -> jdbc.query("SELECT result_retention_days, log_retention_days, report_retention_days, "
                    + "temp_retention_hours, owner_team, owner_contact FROM lifecycle_policies WHERE id = 'default'",
                    rs -> {
                        Map<String, Object> values = new LinkedHashMap<>();
                        if (rs.next()) {
                            values.put("resultRetentionDays", rs.getInt("result_retention_days"));
                            values.put("logRetentionDays", rs.getInt("log_retention_days"));
                            values.put("reportRetentionDays", rs.getInt("report_retention_days"));
                            values.put("tempRetentionHours", rs.getInt("temp_retention_hours"));
                            values.put("ownerTeam", rs.getString("owner_team"));
                            values.put("ownerContact", rs.getString("owner_contact"));
                        }
                        return values;
                    });
        };
    }

    /** 覆盖当前生效值。字段清单按种类显式写出，不做列名拼接。 */
    @Override
    public void updateCurrent(AdminPolicyKind kind, Map<String, Object> payload, OffsetDateTime now) {
        switch (kind) {
            case BACKUP -> jdbc.update("UPDATE backup_policies SET rpo_minutes = ?, rto_minutes = ?, "
                            + "retention_days = ?, owner_team = ?, owner_contact = ?, updated_at = ? WHERE id = 'default'",
                    integer(payload, "rpoMinutes"), integer(payload, "rtoMinutes"), integer(payload, "retentionDays"),
                    text(payload, "ownerTeam"), text(payload, "ownerContact"), now);
            case LIFECYCLE -> jdbc.update("UPDATE lifecycle_policies SET result_retention_days = ?, "
                            + "log_retention_days = ?, report_retention_days = ?, temp_retention_hours = ?, "
                            + "owner_team = ?, owner_contact = ?, updated_at = ? WHERE id = 'default'",
                    integer(payload, "resultRetentionDays"), integer(payload, "logRetentionDays"),
                    integer(payload, "reportRetentionDays"), integer(payload, "tempRetentionHours"),
                    text(payload, "ownerTeam"), text(payload, "ownerContact"), now);
        }
    }

    /** 按版本号倒序列出历史。 */
    @Override
    public List<AdminPolicyVersion> history(AdminPolicyKind kind) {
        return jdbc.query("SELECT id, policy_key, version_no, payload, created_by, reason, created_at "
                        + "FROM admin_policy_versions WHERE policy_key = ? ORDER BY version_no DESC",
                this::mapVersion, kind.key());
    }

    /** 取指定版本；不属于该种类时返回空。 */
    @Override
    public Optional<AdminPolicyVersion> findVersion(AdminPolicyKind kind, String versionId) {
        return jdbc.query("SELECT id, policy_key, version_no, payload, created_by, reason, created_at "
                        + "FROM admin_policy_versions WHERE policy_key = ? AND id = ?",
                this::mapVersion, kind.key(), versionId).stream().findFirst();
    }

    /** 追加一条版本，版本号取该种类当前最大值 +1。 */
    @Override
    public AdminPolicyVersion append(AdminPolicyKind kind, Map<String, Object> payload, String createdBy,
                                     String reason, OffsetDateTime now) {
        Integer next = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) + 1 FROM admin_policy_versions WHERE policy_key = ?",
                Integer.class, kind.key());
        int versionNo = next == null ? 1 : next;
        String id = Ids.generate("apv_");
        jdbc.update("INSERT INTO admin_policy_versions (id, policy_key, version_no, payload, created_by, reason, created_at) "
                        + "VALUES (?, ?, ?, ?::jsonb, ?, ?, ?)",
                id, kind.key(), versionNo, serialize(payload), createdBy, reason, now);
        return new AdminPolicyVersion(id, kind.key(), versionNo, payload, createdBy, reason, now);
    }

    /** 行映射：payload 以字符串读入再交给 Jackson 解析。 */
    private AdminPolicyVersion mapVersion(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new AdminPolicyVersion(
                rs.getString("id"),
                rs.getString("policy_key"),
                rs.getInt("version_no"),
                deserialize(rs.getString("payload")),
                rs.getString("created_by"),
                rs.getString("reason"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private int integer(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
    }

    private String text(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String serialize(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("策略版本序列化失败", exception);
        }
    }

    private Map<String, Object> deserialize(String value) {
        try {
            return value == null || value.isBlank() ? Map.of() : objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("策略版本快照损坏", exception);
        }
    }
}
