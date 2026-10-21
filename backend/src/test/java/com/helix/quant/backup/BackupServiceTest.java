package com.helix.quant.backup;

import com.helix.quant.admin.AdminBackupOverviewRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BackupServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);

    private BackupProperties properties(Path dir) {
        return new BackupProperties(true, dir.toString(), "pg_dump", "pg_restore", "psql",
                Duration.ofMinutes(10), 1L, 7, "");
    }

    private AdminBackupOverviewRepository overviewWithRetention(int retentionDays) {
        AdminBackupOverviewRepository overview = mock(AdminBackupOverviewRepository.class);
        when(overview.load(any())).thenReturn(new AdminBackupOverviewRepository.Projection(
                60, 240, retentionDays, null, List.of(), null, null, List.of(), null, null));
        return overview;
    }

    @Test
    void successfulDumpIsRecordedAsVerifiedSnapshot(@TempDir Path dir) {
        CommandRunner commands = mock(CommandRunner.class);
        when(commands.run(anyList(), anyMap(), any())).thenReturn(new CommandRunner.Result(0, "ok", ""));
        BackupRepository repository = mock(BackupRepository.class);

        BackupService service = new BackupService(properties(dir), new BackupTarget("h", "5432", "helix", "u", "p"),
                commands, repository, overviewWithRetention(30), CLOCK);
        BackupService.BackupOutcome outcome = service.runBackup();

        assertThat(outcome.succeeded()).isTrue();
        verify(repository).insertRunningSnapshot(anyString(), any(), contains("local:"));
        verify(repository).completeSnapshot(anyString(), eq("SUCCEEDED"), any(), anyLong(), eq("VERIFIED"));
    }

    @Test
    void failedDumpIsRecordedAsFailedSnapshot(@TempDir Path dir) {
        CommandRunner commands = mock(CommandRunner.class);
        when(commands.run(anyList(), anyMap(), any())).thenReturn(new CommandRunner.Result(1, "", "boom"));
        BackupRepository repository = mock(BackupRepository.class);

        BackupService service = new BackupService(properties(dir), new BackupTarget("h", "5432", "helix", "u", "p"),
                commands, repository, overviewWithRetention(30), CLOCK);
        BackupService.BackupOutcome outcome = service.runBackup();

        assertThat(outcome.succeeded()).isFalse();
        verify(repository).completeSnapshot(anyString(), eq("FAILED"), any(), eq(0L), eq("PENDING"));
    }

    @Test
    void unparseableDumpIsRecordedAsFailedSnapshot(@TempDir Path dir) {
        CommandRunner commands = mock(CommandRunner.class);
        // 第一次 pg_dump 成功；第二次 pg_restore --list 失败 → 校验 FAILED
        when(commands.run(anyList(), anyMap(), any()))
                .thenReturn(new CommandRunner.Result(0, "ok", ""), new CommandRunner.Result(1, "", "bad archive"));
        BackupRepository repository = mock(BackupRepository.class);

        BackupService service = new BackupService(properties(dir), new BackupTarget("h", "5432", "helix", "u", "p"),
                commands, repository, overviewWithRetention(30), CLOCK);
        BackupService.BackupOutcome outcome = service.runBackup();

        // 校验失败必须整条记失败：记成 SUCCEEDED 会让巡检和恢复演练以为有可用备份。
        assertThat(outcome.succeeded()).isFalse();
        assertThat(outcome.message()).contains("校验失败");
        verify(repository).completeSnapshot(anyString(), eq("FAILED"), any(), anyLong(), eq("FAILED"));
    }

    @Test
    void retentionRemovesExpiredSnapshots(@TempDir Path dir) {
        CommandRunner commands = mock(CommandRunner.class);
        when(commands.run(anyList(), anyMap(), any())).thenReturn(new CommandRunner.Result(0, "ok", ""));
        BackupRepository repository = mock(BackupRepository.class);
        when(repository.snapshotIdsOlderThan(any())).thenReturn(List.of("bk_old"));

        BackupService service = new BackupService(properties(dir), new BackupTarget("h", "5432", "helix", "u", "p"),
                commands, repository, overviewWithRetention(30), CLOCK);
        service.runBackup();

        verify(repository).deleteSnapshot("bk_old");
    }

    @Test
    void retentionSkippedWhenPolicyUnavailable(@TempDir Path dir) {
        CommandRunner commands = mock(CommandRunner.class);
        when(commands.run(anyList(), anyMap(), any())).thenReturn(new CommandRunner.Result(0, "ok", ""));
        BackupRepository repository = mock(BackupRepository.class);
        AdminBackupOverviewRepository overview = mock(AdminBackupOverviewRepository.class);
        when(overview.load(any())).thenThrow(new RuntimeException("no policy"));

        BackupService service = new BackupService(properties(dir), new BackupTarget("h", "5432", "helix", "u", "p"),
                commands, repository, overview, CLOCK);
        service.runBackup();

        verify(repository, never()).deleteSnapshot(anyString());
    }
}
