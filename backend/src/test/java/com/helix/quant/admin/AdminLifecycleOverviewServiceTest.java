package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminLifecycleOverviewServiceTest {
    @Test
    void mapsProjectionToStableLifecycleOverview() {
        AdminLifecycleOverviewRepository repository = mock(AdminLifecycleOverviewRepository.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        when(repository.load(now)).thenReturn(new AdminLifecycleOverviewRepository.Projection(
                90, 14, 30, 48,
                new AdminLifecycleOverviewRepository.CleanupRunRow("cleanup_1", now.minusHours(1), now.minusMinutes(55), "SUCCEEDED", 100, 20, 3, 2, null),
                new AdminLifecycleOverviewRepository.SummaryRow(60, 20, 10, 2, 1024L),
                List.of(new AdminLifecycleOverviewRepository.ArtifactRow("art_1", "report", "ELIGIBLE", now.minusDays(31), now.minusDays(1), 100L, "run_1", "retention expired")),
                List.of(new AdminLifecycleOverviewRepository.AlertRow("ORPHAN_ARTIFACT", "warning", "发现孤儿产物", "需要对账", "lifecycle", "检查临时对象")),
                "platform-ops", "ops@helix.local"));

        AdminLifecycleOverview overview = new AdminLifecycleOverviewService(repository).get(now);

        assertEquals(90, overview.policy().resultRetentionDays());
        assertEquals("cleanup_1", overview.latestCleanupRun().id());
        assertEquals(2, overview.summary().orphanArtifacts());
        assertEquals("art_1", overview.recentArtifacts().get(0).id());
        assertEquals("platform-ops", overview.owner().team());
    }

    @Test
    void preservesMissingOperationalRecords() {
        AdminLifecycleOverviewRepository repository = mock(AdminLifecycleOverviewRepository.class);
        OffsetDateTime now = OffsetDateTime.parse("2026-08-14T07:00:00Z");
        when(repository.load(now)).thenReturn(new AdminLifecycleOverviewRepository.Projection(
                90, 14, 30, 48, null, new AdminLifecycleOverviewRepository.SummaryRow(0, 0, 0, 0, 0), List.of(), List.of(), "ops", null));

        AdminLifecycleOverview overview = new AdminLifecycleOverviewService(repository).get(now);

        assertNull(overview.latestCleanupRun());
        assertEquals(0, overview.recentArtifacts().size());
    }
}
