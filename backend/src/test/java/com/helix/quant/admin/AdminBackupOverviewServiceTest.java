package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminBackupOverviewServiceTest {
    @Test
    void mapsRepositoryProjectionToStableApiOverview() {
        AdminBackupOverviewRepository repository = mock(AdminBackupOverviewRepository.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        when(repository.load(now)).thenReturn(new AdminBackupOverviewRepository.Projection(
                60, 240, 30,
                new AdminBackupOverviewRepository.BackupRow("backup_1", now.minusMinutes(30), "SUCCEEDED", 100L, "VERIFIED", "object-storage"),
                List.of(), null, null, List.of(), "platform-ops", "platform-ops@helix.local"));

        AdminBackupOverview overview = new AdminBackupOverviewService(repository).get(now);

        assertEquals(60, overview.policy().rpoMinutes());
        assertEquals("backup_1", overview.latestBackup().id());
        assertEquals("platform-ops", overview.owner().team());
    }

    @Test
    void preservesNullLatestRecords() {
        AdminBackupOverviewRepository repository = mock(AdminBackupOverviewRepository.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        when(repository.load(now)).thenReturn(new AdminBackupOverviewRepository.Projection(
                60, 240, 30, null, List.of(), null, null, List.of(), "platform-ops", "ops@helix.local"));

        AdminBackupOverview overview = new AdminBackupOverviewService(repository).get(now);

        assertNull(overview.latestBackup());
        assertNull(overview.storage());
        assertNull(overview.latestRecoveryDrill());
    }
}
