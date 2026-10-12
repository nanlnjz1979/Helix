package com.helix.quant.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BackupOperationServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);

    private BackupProperties properties(boolean enabled, Path dir) {
        return new BackupProperties(enabled, dir.toString(), "pg_dump", "pg_restore", "psql",
                Duration.ofMinutes(10), 1L, 7, "");
    }

    private BackupOperationService service(BackupProperties properties, BackupService backupService,
                                           StorageCheckService storageCheckService,
                                           RecoveryDrillService recoveryDrillService,
                                           BackupAlertEvaluator alertEvaluator) {
        return new BackupOperationService(properties, backupService, storageCheckService, recoveryDrillService,
                alertEvaluator, CLOCK);
    }

    @Test
    void runsBackupAndReportsTheSnapshotId(@TempDir Path dir) {
        BackupService backupService = mock(BackupService.class);
        when(backupService.runBackup()).thenReturn(new BackupService.BackupOutcome("bk_1", true, "备份成功"));
        BackupAlertEvaluator alerts = mock(BackupAlertEvaluator.class);

        BackupOperationResult result = service(properties(false, dir), backupService, mock(StorageCheckService.class),
                mock(RecoveryDrillService.class), alerts).runBackup();

        assertThat(result.action()).isEqualTo("BACKUP");
        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.backupId()).isEqualTo("bk_1");
        assertThat(result.message()).isEqualTo("备份成功");
        verify(alerts).evaluate();
    }

    @Test
    void manualBackupWorksWhileTheScheduledPipelineIsDisabled(@TempDir Path dir) {
        BackupService backupService = mock(BackupService.class);
        when(backupService.runBackup()).thenReturn(new BackupService.BackupOutcome("bk_1", true, "备份成功"));

        // enabled=false 只关自动定时任务；手动触发必须照常可用，否则这个按钮就白加了。
        BackupOperationResult result = service(properties(false, dir), backupService, mock(StorageCheckService.class),
                mock(RecoveryDrillService.class), mock(BackupAlertEvaluator.class)).runBackup();

        assertThat(result.status()).isEqualTo("SUCCEEDED");
    }

    @Test
    void refusesToRunWhenTheBackupDirectoryIsNotConfigured() {
        BackupProperties blank = new BackupProperties(false, "", "pg_dump", "pg_restore", "psql",
                Duration.ofMinutes(10), 1L, 7, "");
        BackupService backupService = mock(BackupService.class);

        BackupOperationService service = service(blank, backupService, mock(StorageCheckService.class),
                mock(RecoveryDrillService.class), mock(BackupAlertEvaluator.class));

        assertThatThrownBy(service::runBackup).isInstanceOf(BackupNotConfiguredException.class);
        verifyNoInteractions(backupService);
    }

    @Test
    void mapsStorageCheckStatusToSuccessFlag(@TempDir Path dir) {
        StorageCheckService storageCheckService = mock(StorageCheckService.class);
        when(storageCheckService.runCheck()).thenReturn("DEGRADED");
        RecoveryDrillService drills = mock(RecoveryDrillService.class);

        BackupOperationResult result = service(properties(false, dir), mock(BackupService.class), storageCheckService,
                drills, mock(BackupAlertEvaluator.class)).runStorageCheck();

        assertThat(result.action()).isEqualTo("STORAGE_CHECK");
        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.message()).contains("DEGRADED");
    }

    @Test
    void marksAFailedDrillAsFailed(@TempDir Path dir) {
        RecoveryDrillService drills = mock(RecoveryDrillService.class);
        when(drills.runDrill()).thenReturn("FAILED");

        BackupOperationResult result = service(properties(false, dir), mock(BackupService.class),
                mock(StorageCheckService.class), drills, mock(BackupAlertEvaluator.class)).runRecoveryDrill();

        assertThat(result.status()).isEqualTo("FAILED");
    }

    @Test
    void rejectsASecondOperationWhileOneIsStillRunning(@TempDir Path dir) throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        BackupService backupService = mock(BackupService.class);
        when(backupService.runBackup()).thenAnswer(invocation -> {
            entered.countDown();
            release.await();
            return new BackupService.BackupOutcome("bk_1", true, "备份成功");
        });
        BackupOperationService service = service(properties(false, dir), backupService, mock(StorageCheckService.class),
                mock(RecoveryDrillService.class), mock(BackupAlertEvaluator.class));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<BackupOperationResult> first = pool.submit(service::runBackup);
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

            // 备份还在跑：此时任何其它动作都必须被挡下，而不是并发跑第二个 pg_dump。
            assertThatThrownBy(service::runStorageCheck).isInstanceOf(BackupOperationInProgressException.class);

            release.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS).status()).isEqualTo("SUCCEEDED");
        } finally {
            pool.shutdownNow();
        }

        // 第一个跑完后锁必须释放，否则页面会永远提示"已有操作在执行"。
        assertThat(service.runBackup().status()).isEqualTo("SUCCEEDED");
    }

    @Test
    void alertRecalculationFailureDoesNotFailTheOperation(@TempDir Path dir) {
        BackupService backupService = mock(BackupService.class);
        when(backupService.runBackup()).thenReturn(new BackupService.BackupOutcome("bk_1", true, "备份成功"));
        BackupAlertEvaluator alerts = mock(BackupAlertEvaluator.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("告警库不可用")).when(alerts).evaluate();

        BackupOperationResult result = service(properties(false, dir), backupService, mock(StorageCheckService.class),
                mock(RecoveryDrillService.class), alerts).runBackup();

        // 备份本身成功了，告警重算失败不该把它变成失败结果。
        assertThat(result.status()).isEqualTo("SUCCEEDED");
    }
}
