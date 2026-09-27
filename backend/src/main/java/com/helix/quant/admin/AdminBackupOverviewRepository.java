package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public interface AdminBackupOverviewRepository {
    Projection load(OffsetDateTime now);

    record Projection(int rpoMinutes, int rtoMinutes, int retentionDays,
                      BackupRow latestBackup, List<BackupRow> recentBackups,
                      StorageRow storage, RecoveryDrillRow latestRecoveryDrill,
                      List<AlertRow> alerts, String ownerTeam, String ownerContact) { }

    record BackupRow(String id, OffsetDateTime completedAt, String status, long sizeBytes,
                     String checksumStatus, String storage) { }

    record StorageRow(String status, OffsetDateTime lastCheckedAt, long usedBytes,
                      long availableBytes, String message) { }

    record RecoveryDrillRow(String id, OffsetDateTime completedAt, String status,
                            Integer rtoMinutes, String message) { }

    record AlertRow(String code, String severity, String title, String description,
                    String source, String recommendedAction) { }
}
