package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public record AdminLifecycleOverview(
        OffsetDateTime generatedAt,
        Policy policy,
        CleanupRun latestCleanupRun,
        Summary summary,
        List<Artifact> recentArtifacts,
        List<Alert> alerts,
        Owner owner) {

    public AdminLifecycleOverview {
        recentArtifacts = recentArtifacts == null ? List.of() : List.copyOf(recentArtifacts);
        alerts = alerts == null ? List.of() : List.copyOf(alerts);
    }

    public record Policy(int resultRetentionDays, int logRetentionDays, int reportRetentionDays,
                         int tempRetentionHours) { }

    public record CleanupRun(String id, OffsetDateTime startedAt, OffsetDateTime completedAt,
                             String status, long scannedCount, long deletedCount, long skippedCount,
                             long orphanCount, String message) { }

    public record Summary(long activeArtifacts, long eligibleArtifacts, long expiredArtifacts,
                          long orphanArtifacts, long totalBytes) { }

    public record Artifact(String id, String type, String status, OffsetDateTime createdAt,
                           OffsetDateTime expiresAt, long sizeBytes, String runId, String reason) { }

    public record Alert(String code, String severity, String title, String description,
                        String source, String recommendedAction) { }

    public record Owner(String team, String contact) { }
}
