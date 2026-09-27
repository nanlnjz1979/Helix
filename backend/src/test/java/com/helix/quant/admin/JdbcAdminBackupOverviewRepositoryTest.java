package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcAdminBackupOverviewRepositoryTest {
    @Test
    void mapsOperationalProjectionRowsWithoutRawInfrastructureFields() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        OffsetDateTime completedAt = OffsetDateTime.parse("2026-08-14T06:30:00Z");
        when(jdbc.queryForList(contains("FROM backup_policies"))).thenReturn(List.of(Map.of(
                "rpo_minutes", 60, "rto_minutes", 240, "retention_days", 30,
                "owner_team", "platform-ops", "owner_contact", "ops@helix.local")));
        when(jdbc.queryForList(contains("FROM backup_snapshots"))).thenReturn(List.of(Map.of(
                "id", "backup_1", "completed_at", completedAt, "status", "SUCCEEDED",
                "size_bytes", 100L, "checksum_status", "VERIFIED", "storage", "object-storage")));
        when(jdbc.queryForList(contains("FROM backup_storage_checks"))).thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM backup_recovery_drills"))).thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM backup_operational_alerts"))).thenReturn(List.of());

        AdminBackupOverviewRepository repository = new JdbcAdminBackupOverviewRepository(jdbc);
        AdminBackupOverviewRepository.Projection projection = repository.load(completedAt.plusMinutes(30));

        assertEquals(60, projection.rpoMinutes());
        assertEquals("backup_1", projection.latestBackup().id());
        assertEquals("VERIFIED", projection.latestBackup().checksumStatus());
    }
}
