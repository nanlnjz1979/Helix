package com.helix.quant.backup;

import com.helix.quant.admin.AdminBackupOverviewRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 备份告警派生：按当前备份/存储/演练状态重算 {@code backup_operational_alerts} 的 active 集合。
 *
 * <p>每次备份、巡检、演练后调用一次：先 upsert 当前命中的告警，再把未命中的置为 active=false——
 * 这样"告警恢复后自动消失"，页面上的告警表始终是当前真实状态。</p>
 */
@Service
public class BackupAlertEvaluator {

    private final BackupRepository repository;
    private final AdminBackupOverviewRepository overview;
    private final BackupProperties properties;
    private final Clock clock;

    public BackupAlertEvaluator(BackupRepository repository, AdminBackupOverviewRepository overview,
                                BackupProperties properties, Clock clock) {
        this.repository = repository;
        this.overview = overview;
        this.properties = properties;
        this.clock = clock;
    }

    /** 重算告警，返回当前 active 的 code 列表（供测试断言）。 */
    public List<String> evaluate() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        AdminBackupOverviewRepository.Projection projection = overview.load(now);
        List<String> active = new ArrayList<>();

        evaluateBackupAge(projection, now, active);
        evaluateLatestBackup(projection, active);
        evaluateStorage(projection, active);
        evaluateDrill(projection, now, active);

        repository.deactivateAlertsExcept(active);
        return active;
    }

    /** 最近成功备份距今超过 RPO（超 2 倍记 critical）。 */
    private void evaluateBackupAge(AdminBackupOverviewRepository.Projection projection, OffsetDateTime now,
                                   List<String> active) {
        AdminBackupOverviewRepository.BackupRow latestSuccess = projection.recentBackups().stream()
                .filter(row -> "SUCCEEDED".equals(row.status())).findFirst().orElse(null);
        int rpo = Math.max(1, projection.rpoMinutes());
        if (latestSuccess == null || latestSuccess.completedAt() == null) {
            raise(active, "BACKUP_STALE", "critical", "尚无成功备份", "备份从未成功或记录缺失", "确认备份任务已启用");
            return;
        }
        long ageMinutes = Duration.between(latestSuccess.completedAt(), now).toMinutes();
        if (ageMinutes > (long) rpo * 2) {
            raise(active, "BACKUP_STALE", "critical", "备份严重超过 RPO",
                    "最近成功备份距今 " + ageMinutes + " 分钟，超过 RPO " + rpo + " 分钟的两倍", "检查备份任务与磁盘空间");
        } else if (ageMinutes > rpo) {
            raise(active, "BACKUP_STALE", "warning", "备份超过 RPO",
                    "最近成功备份距今 " + ageMinutes + " 分钟，超过 RPO " + rpo + " 分钟", "检查备份任务");
        }
    }

    /** 最近一次备份失败 / 校验失败。 */
    private void evaluateLatestBackup(AdminBackupOverviewRepository.Projection projection, List<String> active) {
        AdminBackupOverviewRepository.BackupRow latest = projection.latestBackup();
        if (latest == null) {
            return;
        }
        if ("FAILED".equals(latest.status())) {
            raise(active, "BACKUP_FAILED", "critical", "最近一次备份失败", "备份 " + latest.id() + " 状态为 FAILED",
                    "查看备份日志并重试");
        }
        if ("FAILED".equals(latest.checksumStatus())) {
            raise(active, "CHECKSUM_FAILED", "critical", "备份校验失败", "备份 " + latest.id() + " 无法被 pg_restore 解析",
                    "重新备份并检查磁盘");
        }
    }

    /** 存储巡检非健康。 */
    private void evaluateStorage(AdminBackupOverviewRepository.Projection projection, List<String> active) {
        AdminBackupOverviewRepository.StorageRow storage = projection.storage();
        if (storage == null || "HEALTHY".equals(storage.status())) {
            return;
        }
        String severity = "FAILED".equals(storage.status()) ? "critical" : "warning";
        raise(active, "STORAGE_LOW", severity, "备份存储异常",
                "存储状态 " + storage.status() + (storage.message() == null ? "" : "：" + storage.message()),
                "清理空间或迁移备份目录");
    }

    /** 恢复演练失败或长期未做。 */
    private void evaluateDrill(AdminBackupOverviewRepository.Projection projection, OffsetDateTime now,
                               List<String> active) {
        AdminBackupOverviewRepository.RecoveryDrillRow drill = projection.latestRecoveryDrill();
        if (drill != null && "FAILED".equals(drill.status())) {
            raise(active, "DRILL_FAILED", "warning", "恢复演练失败",
                    "最近一次演练 " + drill.id() + " 失败" + (drill.message() == null ? "" : "：" + drill.message()),
                    "排查演练失败原因");
        }
        int staleDays = Math.max(1, properties.drillStaleDays());
        if (drill == null || drill.completedAt() == null
                || Duration.between(drill.completedAt(), now).toDays() > staleDays) {
            raise(active, "DRILL_STALE", "info", "恢复演练过期",
                    "超过 " + staleDays + " 天未成功演练恢复流程", "安排一次恢复演练");
        }
    }

    private void raise(List<String> active, String code, String severity, String title, String description,
                       String action) {
        repository.upsertAlert(code, severity, title, description, "backup", action);
        active.add(code);
    }
}
