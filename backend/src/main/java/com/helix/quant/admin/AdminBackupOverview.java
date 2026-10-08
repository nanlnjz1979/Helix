package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 备份与恢复状态总览（管理员看板数据）。
 *
 * @param generatedAt       快照生成时间
 * @param policy            备份策略（RPO/RTO/保留期）
 * @param latestBackup      最近一次备份（无则为 null）
 * @param recentBackups     近期备份列表
 * @param storage           备份存储检查结果（无则为 null）
 * @param latestRecoveryDrill 最近一次恢复演练（无则为 null）
 * @param alerts            运维告警列表
 * @param owner             负责团队与联系方式
 */
public record AdminBackupOverview(
        OffsetDateTime generatedAt,
        Policy policy,
        Backup latestBackup,
        List<Backup> recentBackups,
        Storage storage,
        RecoveryDrill latestRecoveryDrill,
        List<Alert> alerts,
        Owner owner) {

    /** 备份策略：RPO/RTO 单位为分钟，retentionDays 为保留天数。 */
    public record Policy(int rpoMinutes, int rtoMinutes, int retentionDays) { }

    /** 一次备份：sizeBytes 为字节数；checksumStatus 为校验结果；storage 为存储位置标识。 */
    public record Backup(String id, OffsetDateTime completedAt, String status, long sizeBytes,
                         String checksumStatus, String storage) { }

    /** 备份存储检查：usedBytes/availableBytes 为字节数；message 为异常说明。 */
    public record Storage(String status, OffsetDateTime lastCheckedAt, long usedBytes,
                          long availableBytes, String message) { }

    /** 恢复演练：rtoMinutes 为实测恢复耗时（分钟），可能为 null。 */
    public record RecoveryDrill(String id, OffsetDateTime completedAt, String status,
                                Integer rtoMinutes, String message) { }

    /** 备份运维告警：severity 取值 critical/warning/info。 */
    public record Alert(String code, String severity, String title, String description,
                        String source, String recommendedAction) { }

    /** 责任归属：团队与联系方式。 */
    public record Owner(String team, String contact) { }
}
