package com.helix.quant.backup;

import com.helix.quant.admin.AdminBackupOverviewRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BackupAlertEvaluatorTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);
    private static final OffsetDateTime NOW = OffsetDateTime.now(CLOCK);

    private final BackupRepository repository = mock(BackupRepository.class);
    private final AdminBackupOverviewRepository overview = mock(AdminBackupOverviewRepository.class);
    private final BackupProperties properties = new BackupProperties(true, "/tmp", "pg_dump", "pg_restore", "psql",
            Duration.ofMinutes(10), 1L, 7, "");

    private BackupAlertEvaluator evaluator() {
        return new BackupAlertEvaluator(repository, overview, properties, CLOCK);
    }

    private void stub(AdminBackupOverviewRepository.Projection projection) {
        when(overview.load(any())).thenReturn(projection);
    }

    private AdminBackupOverviewRepository.Projection projection(
            AdminBackupOverviewRepository.BackupRow latest, List<AdminBackupOverviewRepository.BackupRow> recent,
            AdminBackupOverviewRepository.StorageRow storage, AdminBackupOverviewRepository.RecoveryDrillRow drill) {
        return new AdminBackupOverviewRepository.Projection(60, 240, 30, latest, recent, storage, drill,
                List.of(), "platform-ops", "ops@helix.local");
    }

    private AdminBackupOverviewRepository.BackupRow backup(String status, String checksum, OffsetDateTime completedAt) {
        return new AdminBackupOverviewRepository.BackupRow("bk_1", completedAt, status, 1024L, checksum, "local");
    }

    private AdminBackupOverviewRepository.StorageRow healthyStorage() {
        return new AdminBackupOverviewRepository.StorageRow("HEALTHY", NOW, 1L, 1L, null);
    }

    private AdminBackupOverviewRepository.RecoveryDrillRow freshDrill() {
        return new AdminBackupOverviewRepository.RecoveryDrillRow("drill_1", NOW, "PASSED", 5, null);
    }

    @Test
    void staleBackupRaisesWarning() {
        AdminBackupOverviewRepository.BackupRow success = backup("SUCCEEDED", "VERIFIED", NOW.minusMinutes(90));
        stub(projection(success, List.of(success), healthyStorage(), freshDrill()));

        List<String> active = evaluator().evaluate();

        assertThat(active).containsExactly("BACKUP_STALE");
        verify(repository).upsertAlert(eq("BACKUP_STALE"), eq("warning"), anyString(), anyString(), eq("backup"), anyString());
        verify(repository).deactivateAlertsExcept(argThat(codes -> codes.contains("BACKUP_STALE")));
    }

    @Test
    void missingSuccessfulBackupRaisesCritical() {
        stub(projection(null, List.of(), healthyStorage(), freshDrill()));

        List<String> active = evaluator().evaluate();

        assertThat(active).contains("BACKUP_STALE");
        verify(repository).upsertAlert(eq("BACKUP_STALE"), eq("critical"), anyString(), anyString(), eq("backup"), anyString());
    }

    @Test
    void failedLatestBackupRaisesCritical() {
        AdminBackupOverviewRepository.BackupRow failed = backup("FAILED", "PENDING", NOW.minusMinutes(5));
        stub(projection(failed, List.of(failed), healthyStorage(), freshDrill()));

        List<String> active = evaluator().evaluate();

        assertThat(active).contains("BACKUP_FAILED");
        verify(repository).upsertAlert(eq("BACKUP_FAILED"), eq("critical"), anyString(), anyString(), eq("backup"), anyString());
    }

    @Test
    void degradedStorageRaisesStorageLow() {
        AdminBackupOverviewRepository.BackupRow success = backup("SUCCEEDED", "VERIFIED", NOW.minusMinutes(5));
        AdminBackupOverviewRepository.StorageRow degraded =
                new AdminBackupOverviewRepository.StorageRow("DEGRADED", NOW, 1L, 1L, "空间不足");
        stub(projection(success, List.of(success), degraded, freshDrill()));

        List<String> active = evaluator().evaluate();

        assertThat(active).contains("STORAGE_LOW");
    }

    @Test
    void healthyStateHasNoAlerts() {
        AdminBackupOverviewRepository.BackupRow success = backup("SUCCEEDED", "VERIFIED", NOW.minusMinutes(5));
        stub(projection(success, List.of(success), healthyStorage(), freshDrill()));

        List<String> active = evaluator().evaluate();

        assertThat(active).isEmpty();
        verify(repository).deactivateAlertsExcept(java.util.List.of());
    }
}
