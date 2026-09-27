package com.helix.quant.admin;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class AdminLifecycleOverviewService {
    private final AdminLifecycleOverviewRepository repository;
    private final Clock clock;

    @Autowired
    public AdminLifecycleOverviewService(AdminLifecycleOverviewRepository repository) {
        this(repository, Clock.systemUTC());
    }

    AdminLifecycleOverviewService(AdminLifecycleOverviewRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public AdminLifecycleOverview get() {
        return get(OffsetDateTime.now(clock));
    }

    AdminLifecycleOverview get(OffsetDateTime now) {
        AdminLifecycleOverviewRepository.Projection projection = repository.load(now);
        return new AdminLifecycleOverview(now,
                new AdminLifecycleOverview.Policy(projection.resultRetentionDays(), projection.logRetentionDays(),
                        projection.reportRetentionDays(), projection.tempRetentionHours()),
                cleanup(projection.latestCleanupRun()),
                new AdminLifecycleOverview.Summary(projection.summary().activeArtifacts(), projection.summary().eligibleArtifacts(),
                        projection.summary().expiredArtifacts(), projection.summary().orphanArtifacts(), projection.summary().totalBytes()),
                projection.recentArtifacts().stream().map(this::artifact).toList(),
                projection.alerts().stream().map(this::alert).toList(),
                new AdminLifecycleOverview.Owner(projection.ownerTeam(), projection.ownerContact()));
    }

    private AdminLifecycleOverview.CleanupRun cleanup(AdminLifecycleOverviewRepository.CleanupRunRow row) {
        return row == null ? null : new AdminLifecycleOverview.CleanupRun(row.id(), row.startedAt(), row.completedAt(), row.status(),
                row.scannedCount(), row.deletedCount(), row.skippedCount(), row.orphanCount(), row.message());
    }

    private AdminLifecycleOverview.Artifact artifact(AdminLifecycleOverviewRepository.ArtifactRow row) {
        return new AdminLifecycleOverview.Artifact(row.id(), row.type(), row.status(), row.createdAt(), row.expiresAt(),
                row.sizeBytes(), row.runId(), row.reason());
    }

    private AdminLifecycleOverview.Alert alert(AdminLifecycleOverviewRepository.AlertRow row) {
        return new AdminLifecycleOverview.Alert(row.code(), row.severity(), row.title(), row.description(), row.source(), row.recommendedAction());
    }
}
