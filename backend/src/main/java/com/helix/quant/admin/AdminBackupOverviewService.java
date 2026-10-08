package com.helix.quant.admin;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 备份状态总览服务：将仓库投影映射为对外展示模型。
 *
 * <p>两个构造重载分别用于生产装配与测试（可注入固定 {@link Clock}）。
 */
@Service
public class AdminBackupOverviewService {
    private final AdminBackupOverviewRepository repository;
    private final Clock clock;

    @Autowired
    public AdminBackupOverviewService(AdminBackupOverviewRepository repository) {
        this(repository, Clock.systemUTC());
    }

    AdminBackupOverviewService(AdminBackupOverviewRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 以当前时钟时间生成备份状态总览。 */
    public AdminBackupOverview get() {
        return get(OffsetDateTime.now(clock));
    }

    /** 以指定基准时间生成总览（包级可见，供测试固定时间）。 */
    AdminBackupOverview get(OffsetDateTime now) {
        AdminBackupOverviewRepository.Projection projection = repository.load(now);
        return new AdminBackupOverview(now,
                new AdminBackupOverview.Policy(projection.rpoMinutes(), projection.rtoMinutes(), projection.retentionDays()),
                backup(projection.latestBackup()), projection.recentBackups().stream().map(this::backup).toList(),
                storage(projection.storage()), drill(projection.latestRecoveryDrill()),
                projection.alerts().stream().map(this::alert).toList(),
                new AdminBackupOverview.Owner(projection.ownerTeam(), projection.ownerContact()));
    }

    private AdminBackupOverview.Backup backup(AdminBackupOverviewRepository.BackupRow row) {
        return row == null ? null : new AdminBackupOverview.Backup(row.id(), row.completedAt(), row.status(), row.sizeBytes(), row.checksumStatus(), row.storage());
    }

    private AdminBackupOverview.Storage storage(AdminBackupOverviewRepository.StorageRow row) {
        return row == null ? null : new AdminBackupOverview.Storage(row.status(), row.lastCheckedAt(), row.usedBytes(), row.availableBytes(), row.message());
    }

    private AdminBackupOverview.RecoveryDrill drill(AdminBackupOverviewRepository.RecoveryDrillRow row) {
        return row == null ? null : new AdminBackupOverview.RecoveryDrill(row.id(), row.completedAt(), row.status(), row.rtoMinutes(), row.message());
    }

    private AdminBackupOverview.Alert alert(AdminBackupOverviewRepository.AlertRow row) {
        return new AdminBackupOverview.Alert(row.code(), row.severity(), row.title(), row.description(), row.source(), row.recommendedAction());
    }
}
