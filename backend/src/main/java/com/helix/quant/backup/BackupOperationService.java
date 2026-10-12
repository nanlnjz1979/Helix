package com.helix.quant.backup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 手动备份操作的编排：给「立即备份 / 存储巡检 / 恢复演练」三个动作套上配置校验与并发互斥。
 *
 * <p>与 {@link BackupScheduler} 的关系：调度器只在 {@code helix.backup.enabled=true} 时装配，负责自动跑；
 * 本服务始终可用，供管理后台手动触发，因此**不依赖 {@code enabled}**，只用 {@link BackupProperties#requireOperable()}
 * 校验目录与命令配置。</p>
 *
 * <p>并发互斥用一把全局锁而不是每个动作一把：三者都会写备份目录或临时库，且由外部命令驱动、耗时从数秒到数十秒，
 * 同一时刻只允许一个在跑。重复点击或多人同时触发时，后来者直接得到"已有操作在执行"，而不是并发跑两个 pg_dump。</p>
 */
@Service
public class BackupOperationService {
    private static final Logger log = LoggerFactory.getLogger(BackupOperationService.class);

    private final BackupProperties properties;
    private final BackupService backupService;
    private final StorageCheckService storageCheckService;
    private final RecoveryDrillService recoveryDrillService;
    private final BackupAlertEvaluator alertEvaluator;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public BackupOperationService(BackupProperties properties, BackupService backupService,
                                  StorageCheckService storageCheckService, RecoveryDrillService recoveryDrillService,
                                  BackupAlertEvaluator alertEvaluator, Clock clock) {
        this.properties = properties;
        this.backupService = backupService;
        this.storageCheckService = storageCheckService;
        this.recoveryDrillService = recoveryDrillService;
        this.alertEvaluator = alertEvaluator;
        this.clock = clock;
    }

    /** 立即执行一次备份。 */
    public BackupOperationResult runBackup() {
        return guarded("BACKUP", () -> {
            BackupService.BackupOutcome outcome = backupService.runBackup();
            return new Outcome(outcome.succeeded(), outcome.id(), outcome.message());
        });
    }

    /** 立即执行一次存储巡检。 */
    public BackupOperationResult runStorageCheck() {
        return guarded("STORAGE_CHECK", () -> {
            String status = storageCheckService.runCheck();
            return new Outcome(!"FAILED".equals(status), null, "存储巡检结果：" + status);
        });
    }

    /** 立即执行一次恢复演练（恢复到临时库，不触碰生产库）。 */
    public BackupOperationResult runRecoveryDrill() {
        return guarded("RECOVERY_DRILL", () -> {
            String status = recoveryDrillService.runDrill();
            return new Outcome("PASSED".equals(status), null, "恢复演练结果：" + status);
        });
    }

    /** 校验配置 → 抢锁 → 执行 → 重算告警 → 释放锁。 */
    private BackupOperationResult guarded(String action, Supplier<Outcome> body) {
        properties.requireOperable();
        if (!running.compareAndSet(false, true)) {
            throw new BackupOperationInProgressException("已有备份操作正在执行，请等待其完成后再试");
        }
        try {
            Outcome outcome = body.get();
            evaluateAlerts();
            return new BackupOperationResult(action, outcome.succeeded() ? "SUCCEEDED" : "FAILED",
                    outcome.backupId(), outcome.message(), OffsetDateTime.now(clock));
        } finally {
            running.set(false);
        }
    }

    /** 重算告警：失败只记日志，不改变本次操作的结果。 */
    private void evaluateAlerts() {
        try {
            alertEvaluator.evaluate();
        } catch (RuntimeException exception) {
            log.warn("备份告警重算异常：{}", exception.getMessage());
        }
    }

    /** 动作内部结果：是否成功、可选的快照 ID、说明。 */
    private record Outcome(boolean succeeded, String backupId, String message) { }
}
