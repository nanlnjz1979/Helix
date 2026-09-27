package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcAdminLifecycleOverviewRepositoryTest {
    @Test
    void mapsLifecycleProjectionRows() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        when(jdbc.queryForList(contains("FROM lifecycle_policies"))).thenReturn(List.of(Map.of(
                "result_retention_days", 90, "log_retention_days", 14,
                "report_retention_days", 30, "temp_retention_hours", 48,
                "owner_team", "platform-ops", "owner_contact", "ops@helix.local")));
        Map<String, Object> cleanup = new HashMap<>();
        cleanup.put("id", "cleanup_1");
        cleanup.put("started_at", now.minusHours(1));
        cleanup.put("completed_at", now.minusMinutes(55));
        cleanup.put("status", "SUCCEEDED");
        cleanup.put("scanned_count", 100);
        cleanup.put("deleted_count", 20);
        cleanup.put("skipped_count", 3);
        cleanup.put("orphan_count", 2);
        cleanup.put("message", null);
        when(jdbc.queryForList(contains("FROM lifecycle_cleanup_runs"))).thenReturn(List.of(cleanup));
        when(jdbc.queryForList(contains("FROM lifecycle_artifact_projections"))).thenReturn(List.of(Map.of(
                "active_count", 60L, "eligible_count", 20L, "expired_count", 10L,
                "orphan_count", 2L, "total_bytes", 1024L)));
        when(jdbc.queryForList(contains("SELECT id, artifact_type"))).thenReturn(List.of(Map.of(
                "id", "art_1", "artifact_type", "report", "status", "ELIGIBLE",
                "created_at", now.minusDays(31), "expires_at", now.minusDays(1),
                "size_bytes", 100L, "run_id", "run_1", "reason", "retention expired")));
        when(jdbc.queryForList(contains("FROM lifecycle_operational_alerts"))).thenReturn(List.of(Map.of(
                "code", "ORPHAN_ARTIFACT", "severity", "warning", "title", "发现孤儿产物",
                "description", "需要对账", "source", "lifecycle", "recommended_action", "检查临时对象")));

        AdminLifecycleOverviewRepository repository = new JdbcAdminLifecycleOverviewRepository(jdbc);
        AdminLifecycleOverviewRepository.Projection projection = repository.load(now);

        assertEquals(90, projection.resultRetentionDays());
        assertEquals("cleanup_1", projection.latestCleanupRun().id());
        assertEquals(20, projection.summary().eligibleArtifacts());
        assertEquals("art_1", projection.recentArtifacts().get(0).id());
    }
}
