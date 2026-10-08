package com.helix.quant.backtest;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * {@link BacktestArtifactRepository} 的 JDBC 实现，操作 {@code backtest_artifacts} 表。
 * {@code saveIfAbsent} 幂等：主键冲突（同一 artifact 重复登记）时返回 false，不覆盖既有记录。
 */
@Repository
public class JdbcBacktestArtifactRepository implements BacktestArtifactRepository {
    private final JdbcOperations jdbc;

    public JdbcBacktestArtifactRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }

    @Override
    public boolean saveIfAbsent(BacktestArtifact artifact) {
        try {
            jdbc.update("INSERT INTO backtest_artifacts(artifact_id, run_id, owner_id, name, status, object_key, "
                            + "format, content_type, size_bytes, sha256, created_at, expires_at, revoked_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    artifact.artifactId(), artifact.runId(), artifact.ownerId(), artifact.name(),
                    artifact.status().wireValue(), artifact.objectKey(), artifact.format(), artifact.contentType(),
                    artifact.sizeBytes(), artifact.sha256(), artifact.createdAt(), artifact.expiresAt(), artifact.revokedAt());
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public Optional<BacktestArtifact> findByRunAndName(String runId, String name) {
        return jdbc.query("SELECT artifact_id, run_id, owner_id, name, status, object_key, format, content_type, "
                        + "size_bytes, sha256, created_at, expires_at, revoked_at FROM backtest_artifacts "
                        + "WHERE run_id = ? AND name = ?", this::map, runId, name).stream().findFirst();
    }

    @Override
    public List<BacktestArtifact> findByRun(String runId) {
        return jdbc.query("SELECT artifact_id, run_id, owner_id, name, status, object_key, format, content_type, "
                        + "size_bytes, sha256, created_at, expires_at, revoked_at FROM backtest_artifacts "
                        + "WHERE run_id = ? ORDER BY name ASC", this::map, runId);
    }

    private BacktestArtifact map(ResultSet rs, int rowNum) throws SQLException {
        return new BacktestArtifact(rs.getString("artifact_id"), rs.getString("run_id"), rs.getString("owner_id"),
                rs.getString("name"), BacktestArtifactStatus.fromWireValue(rs.getString("status")),
                rs.getString("object_key"), rs.getString("format"), rs.getString("content_type"),
                rs.getObject("size_bytes", Long.class), rs.getString("sha256"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("revoked_at", OffsetDateTime.class));
    }
}
