package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * PrivacyExportRepository 的 JDBC 实现（表 privacy_exports）。
 * consumeForDownload 以单条 UPDATE ... RETURNING 原子完成「标记已下载并取回」，
 * 条件含 user_id 归属、未下载、未过期，避免重复或越权下载。
 */
@Repository
public class JdbcPrivacyExportRepository implements PrivacyExportRepository {
    private final JdbcOperations jdbc;

    public JdbcPrivacyExportRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PrivacyExport save(PrivacyExport export) {
        jdbc.update("INSERT INTO privacy_exports(id,user_id,scope,payload_json,expires_at,created_at) "
                        + "VALUES (?,?,?,?,?,?)", export.id(), export.userId(), export.scope(),
                export.payloadJson(), export.expiresAt(), export.createdAt());
        return export;
    }

    @Override
    public Optional<PrivacyExport> consumeForDownload(String userId, String exportId, OffsetDateTime now) {
        return jdbc.query("UPDATE privacy_exports SET downloaded_at=CURRENT_TIMESTAMP "
                        + "WHERE id=? AND user_id=? AND downloaded_at IS NULL AND expires_at > ? "
                        + "RETURNING id,user_id,scope,payload_json,expires_at,downloaded_at,created_at",
                this::map, exportId, userId, now).stream().findFirst();
    }

    private PrivacyExport map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new PrivacyExport(rs.getString("id"), rs.getString("user_id"), rs.getString("scope"),
                rs.getString("payload_json"), rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("downloaded_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
