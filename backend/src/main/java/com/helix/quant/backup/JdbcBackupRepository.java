package com.helix.quant.backup;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/** {@link BackupRepository} 的 JDBC 实现。 */
@Repository
public class JdbcBackupRepository implements BackupRepository {
    private final JdbcOperations jdbc;

    public JdbcBackupRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertRunningSnapshot(String id, OffsetDateTime startedAt, String storage) {
        jdbc.update("INSERT INTO backup_snapshots(id, status, checksum_status, storage, size_bytes, created_at) "
                + "VALUES (?, 'RUNNING', 'PENDING', ?, 0, ?)", id, storage, startedAt);
    }

    @Override
    public void completeSnapshot(String id, String status, OffsetDateTime completedAt, long sizeBytes,
                                 String checksumStatus) {
        jdbc.update("UPDATE backup_snapshots SET status = ?, completed_at = ?, size_bytes = ?, checksum_status = ? "
                + "WHERE id = ?", status, completedAt, sizeBytes, checksumStatus, id);
    }

    @Override
    public List<String> snapshotIdsOlderThan(OffsetDateTime cutoff) {
        return jdbc.queryForList("SELECT id FROM backup_snapshots WHERE completed_at IS NOT NULL AND completed_at < ?",
                String.class, cutoff);
    }

    @Override
    public void deleteSnapshot(String id) {
        jdbc.update("DELETE FROM backup_snapshots WHERE id = ?", id);
    }

    @Override
    public void insertStorageCheck(String id, OffsetDateTime checkedAt, String status, long usedBytes,
                                   long availableBytes, String message) {
        jdbc.update("INSERT INTO backup_storage_checks(id, checked_at, status, used_bytes, available_bytes, message) "
                + "VALUES (?, ?, ?, ?, ?, ?)", id, checkedAt, status, usedBytes, availableBytes, message);
    }

    @Override
    public void insertRecoveryDrill(String id, OffsetDateTime completedAt, String status, Integer rtoMinutes,
                                    String message) {
        jdbc.update("INSERT INTO backup_recovery_drills(id, completed_at, status, rto_minutes, message) "
                + "VALUES (?, ?, ?, ?, ?)", id, completedAt, status, rtoMinutes, message);
    }

    @Override
    public void upsertAlert(String code, String severity, String title, String description, String source,
                            String recommendedAction) {
        jdbc.update("INSERT INTO backup_operational_alerts"
                + "(code, severity, title, description, source, recommended_action, active, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP) "
                + "ON CONFLICT (code) DO UPDATE SET severity = EXCLUDED.severity, title = EXCLUDED.title, "
                + "description = EXCLUDED.description, source = EXCLUDED.source, "
                + "recommended_action = EXCLUDED.recommended_action, active = TRUE, created_at = CURRENT_TIMESTAMP",
                code, severity, title, description, source, recommendedAction);
    }

    @Override
    public void deactivateAlertsExcept(Collection<String> activeCodes) {
        if (activeCodes == null || activeCodes.isEmpty()) {
            jdbc.update("UPDATE backup_operational_alerts SET active = FALSE WHERE active = TRUE");
            return;
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(activeCodes.size(), "?"));
        jdbc.update("UPDATE backup_operational_alerts SET active = FALSE WHERE active = TRUE AND code NOT IN ("
                + placeholders + ")", activeCodes.toArray());
    }
}
