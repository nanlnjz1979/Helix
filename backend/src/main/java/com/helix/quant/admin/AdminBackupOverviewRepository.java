package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/** 备份状态总览的数据读取端口；各 Row 记录与 {@link AdminBackupOverview} 的展示记录一一对应。 */
public interface AdminBackupOverviewRepository {
    /** 以 now 为基准加载备份状态投影。 */
    Projection load(OffsetDateTime now);

    /** 备份状态原始投影；latestBackup/storage/latestRecoveryDrill 可能为 null。 */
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
