package com.helix.quant.backup;

import com.helix.quant.admin.AdminBackupOverviewRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecoveryDrillServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);

    private BackupProperties properties(Path dir) {
        return new BackupProperties(true, dir.toString(), "pg_dump", "pg_restore", "psql",
                Duration.ofMinutes(10), 1L, 7, "");
    }

    private AdminBackupOverviewRepository overview(List<AdminBackupOverviewRepository.BackupRow> backups) {
        AdminBackupOverviewRepository overview = mock(AdminBackupOverviewRepository.class);
        when(overview.load(any())).thenReturn(new AdminBackupOverviewRepository.Projection(
                60, 240, 30, null, backups, null, null, List.of(), null, null));
        return overview;
    }

    @Test
    void drillPassesWhenRestoreAndProbeSucceed(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("bk_1.dump"), "dummy");
        AdminBackupOverviewRepository.BackupRow success = new AdminBackupOverviewRepository.BackupRow(
                "bk_1", OffsetDateTime.now(CLOCK), "SUCCEEDED", 1L, "VERIFIED", "local");
        CommandRunner commands = mock(CommandRunner.class);
        when(commands.run(anyList(), anyMap(), any())).thenReturn(new CommandRunner.Result(0, "42", ""));
        BackupRepository repository = mock(BackupRepository.class);

        RecoveryDrillService service = new RecoveryDrillService(properties(dir),
                new BackupTarget("h", "5432", "helix", "u", "p"), commands, repository, overview(List.of(success)), CLOCK);

        assertThat(service.runDrill()).isEqualTo("PASSED");
        verify(repository).insertRecoveryDrill(anyString(), any(), eq("PASSED"), any(), anyString());
    }

    @Test
    void drillFailsWhenNoSuccessfulBackupExists(@TempDir Path dir) {
        CommandRunner commands = mock(CommandRunner.class);
        BackupRepository repository = mock(BackupRepository.class);

        RecoveryDrillService service = new RecoveryDrillService(properties(dir),
                new BackupTarget("h", "5432", "helix", "u", "p"), commands, repository, overview(List.of()), CLOCK);

        assertThat(service.runDrill()).isEqualTo("FAILED");
        verify(repository).insertRecoveryDrill(anyString(), any(), eq("FAILED"), any(), eq("没有可用的成功备份"));
    }
}
