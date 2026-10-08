package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 数据/制品生命周期与清理状态总览（管理员看板数据）。
 *
 * @param generatedAt     快照生成时间
 * @param policy          保留策略
 * @param latestCleanupRun 最近一次清理运行（无则为 null）
 * @param summary         制品状态汇总
 * @param recentArtifacts 近期制品列表
 * @param alerts          运维告警列表
 * @param owner           负责团队与联系方式
 */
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

    /** 保留策略：各 *_retention 以天为单位，tempRetentionHours 以小时为单位。 */
    public record Policy(int resultRetentionDays, int logRetentionDays, int reportRetentionDays,
                         int tempRetentionHours) { }

    /** 一次清理运行：scanned/deleted/skipped/orphan 为各类计数。 */
    public record CleanupRun(String id, OffsetDateTime startedAt, OffsetDateTime completedAt,
                             String status, long scannedCount, long deletedCount, long skippedCount,
                             long orphanCount, String message) { }

    /** 制品汇总：active/eligible/expired/orphan 为各状态数量，totalBytes 为总字节数。 */
    public record Summary(long activeArtifacts, long eligibleArtifacts, long expiredArtifacts,
                          long orphanArtifacts, long totalBytes) { }

    /** 单个制品：status 取值 ACTIVE/ELIGIBLE/EXPIRED/ORPHANED；runId 关联产出它的回测。 */
    public record Artifact(String id, String type, String status, OffsetDateTime createdAt,
                           OffsetDateTime expiresAt, long sizeBytes, String runId, String reason) { }

    /** 生命周期运维告警：severity 取值 critical/warning/info。 */
    public record Alert(String code, String severity, String title, String description,
                        String source, String recommendedAction) { }

    /** 责任归属：团队与联系方式。 */
    public record Owner(String team, String contact) { }
}
