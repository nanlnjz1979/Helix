package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/** 生命周期状态总览的数据读取端口；各 Row 记录与 {@link AdminLifecycleOverview} 的展示记录一一对应。 */
public interface AdminLifecycleOverviewRepository {
    /** 以 now 为基准加载生命周期状态投影。 */
    Projection load(OffsetDateTime now);

    /** 生命周期状态原始投影；latestCleanupRun 可能为 null。 */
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
