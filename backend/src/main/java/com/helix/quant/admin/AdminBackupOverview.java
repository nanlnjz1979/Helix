package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public record AdminBackupOverview(
        OffsetDateTime generatedAt,
        Policy policy,
        Backup latestBackup,
        List<Backup> recentBackups,
        Storage storage,
        RecoveryDrill latestRecoveryDrill,
        List<Alert> alerts,
        Owner owner) {

    public record Policy(int rpoMinutes, int rtoMinutes, int retentionDays) { }

    public record Backup(String id, OffsetDateTime completedAt, String status, long sizeBytes,
                         String checksumStatus, String storage) { }

    public record Storage(String status, OffsetDateTime lastCheckedAt, long usedBytes,
                          long availableBytes, String message) { }

    public record RecoveryDrill(String id, OffsetDateTime completedAt, String status,
                                Integer rtoMinutes, String message) { }

    public record Alert(String code, String severity, String title, String description,
                        String source, String recommendedAction) { }

    public record Owner(String team, String contact) { }
}
