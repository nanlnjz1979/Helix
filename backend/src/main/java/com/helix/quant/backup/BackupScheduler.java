package com.helix.quant.backup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 备份调度器：定时触发备份、存储巡检、恢复演练，并在每次之后重算告警。
 *
 * <p>仅在 {@code helix.backup.enabled=true} 时装配——高风险操作不默认开启。每步各自 try/catch，
 * 单步失败不影响其余步骤，也不打断调度循环。</p>
 */
@Component
@ConditionalOnProperty(prefix = "helix.backup", name = "enabled", havingValue = "true")
public class BackupScheduler {
    private static final Logger log = LoggerFactory.getLogger(BackupScheduler.class);

    private final BackupService backupService;
    private final StorageCheckService storageCheckService;
    private final RecoveryDrillService recoveryDrillService;
    private final BackupAlertEvaluator alertEvaluator;

    public BackupScheduler(BackupProperties properties, BackupService backupService,
                           StorageCheckService storageCheckService, RecoveryDrillService recoveryDrillService,
                           BackupAlertEvaluator alertEvaluator) {
        properties.requireComplete();
        this.backupService = backupService;
        this.storageCheckService = storageCheckService;
        this.recoveryDrillService = recoveryDrillService;
        this.alertEvaluator = alertEvaluator;
    }

    /** 定时备份（默认每 30 分钟）。 */
    @Scheduled(initialDelayString = "${helix.backup.initial-delay-ms:60000}",
            fixedDelayString = "${helix.backup.backup-interval-ms:1800000}")
    public void backup() {
        try {
            BackupService.BackupOutcome outcome = backupService.runBackup();
            if (!outcome.succeeded()) {
                log.warn("定时备份失败 {}：{}", outcome.id(), outcome.message());
            }
        } catch (RuntimeException exception) {
            log.warn("定时备份异常：{}", exception.getMessage());
        }
        evaluateAlerts();
    }

    /** 定时存储巡检（默认每小时）。 */
    @Scheduled(initialDelayString = "${helix.backup.initial-delay-ms:60000}",
            fixedDelayString = "${helix.backup.storage-check-interval-ms:3600000}")
    public void storageCheck() {
        try {
            storageCheckService.runCheck();
        } catch (RuntimeException exception) {
            log.warn("存储巡检异常：{}", exception.getMessage());
        }
        evaluateAlerts();
    }

    /** 定时恢复演练（默认每 7 天）。 */
    @Scheduled(initialDelayString = "${helix.backup.drill-initial-delay-ms:300000}",
            fixedDelayString = "${helix.backup.drill-interval-ms:604800000}")
    public void recoveryDrill() {
        try {
            recoveryDrillService.runDrill();
        } catch (RuntimeException exception) {
            log.warn("恢复演练异常：{}", exception.getMessage());
        }
        evaluateAlerts();
    }

    private void evaluateAlerts() {
        try {
            alertEvaluator.evaluate();
        } catch (RuntimeException exception) {
            log.warn("备份告警重算异常：{}", exception.getMessage());
        }
    }
}
