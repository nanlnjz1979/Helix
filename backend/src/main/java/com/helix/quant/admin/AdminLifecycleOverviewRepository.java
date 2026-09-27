package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public interface AdminLifecycleOverviewRepository {
    Projection load(OffsetDateTime now);

    record Projection(int resultRetentionDays, int logRetentionDays, int reportRetentionDays,
                      int tempRetentionHours, CleanupRunRow latestCleanupRun, SummaryRow summary,
                      List<ArtifactRow> recentArtifacts, List<AlertRow> alerts,
                      String ownerTeam, String ownerContact) { }

    record CleanupRunRow(String id, OffsetDateTime startedAt, OffsetDateTime completedAt,
                         String status, long scannedCount, long deletedCount, long skippedCount,
                         long orphanCount, String message) { }

    record SummaryRow(long activeArtifacts, long eligibleArtifacts, long expiredArtifacts,
                      long orphanArtifacts, long totalBytes) { }

    record ArtifactRow(String id, String type, String status, OffsetDateTime createdAt,
                       OffsetDateTime expiresAt, long sizeBytes, String runId, String reason) { }

    record AlertRow(String code, String severity, String title, String description,
                    String source, String recommendedAction) { }
}
