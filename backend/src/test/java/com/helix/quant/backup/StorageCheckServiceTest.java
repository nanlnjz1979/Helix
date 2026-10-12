package com.helix.quant.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class StorageCheckServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC);

    private BackupProperties properties(Path dir, long minFreeBytes) {
        return new BackupProperties(true, dir.toString(), "pg_dump", "pg_restore", "psql",
                Duration.ofMinutes(10), minFreeBytes, 7, "");
    }

    @Test
    void healthyWhenPlentyOfFreeSpace(@TempDir Path dir) {
        BackupRepository repository = mock(BackupRepository.class);
        StorageCheckService service = new StorageCheckService(properties(dir, 1L), repository, CLOCK);

        assertThat(service.runCheck()).isEqualTo("HEALTHY");
        verify(repository).insertStorageCheck(anyString(), any(), eq("HEALTHY"), anyLong(), anyLong(), isNull());
    }

    @Test
    void degradedWhenBelowThreshold(@TempDir Path dir) {
        BackupRepository repository = mock(BackupRepository.class);
        StorageCheckService service = new StorageCheckService(properties(dir, Long.MAX_VALUE), repository, CLOCK);

        assertThat(service.runCheck()).isEqualTo("DEGRADED");
        verify(repository).insertStorageCheck(anyString(), any(), eq("DEGRADED"), anyLong(), anyLong(), anyString());
    }
}
