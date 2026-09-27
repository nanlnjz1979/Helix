package com.helix.quant.admin;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class AdminOverviewService {
    private final AdminOverviewRepository repository;
    private final GatewayOperationsClient gatewayOperationsClient;
    private final Clock clock;

    @Autowired
    public AdminOverviewService(AdminOverviewRepository repository, GatewayOperationsClient gatewayOperationsClient) {
        this(repository, gatewayOperationsClient, Clock.systemUTC());
    }

    public AdminOverviewService(AdminOverviewRepository repository) {
        this(repository, null, Clock.systemUTC());
    }

    public AdminOverviewService(AdminOverviewRepository repository, Clock clock) {
        this(repository, null, clock);
    }

    public AdminOverviewService(AdminOverviewRepository repository, GatewayOperationsClient gatewayOperationsClient,
                                Clock clock) {
        this.repository = repository;
        this.gatewayOperationsClient = gatewayOperationsClient;
        this.clock = clock;
    }

    public AdminOverview get() {
        return get(OffsetDateTime.now(clock));
    }

    AdminOverview get(OffsetDateTime now) {
        AdminOverviewRepository.Aggregates a = repository.load(now);
        return new AdminOverview(now,
                new AdminOverview.Runs(a.totalRuns(), a.queueWaiting(), a.statusCounts(), a.failedLast24h(), a.timedOutLast24h()),
                new AdminOverview.Outbox(a.pendingOutbox(), a.failedOutbox(), a.oldestPendingAt()),
                new AdminOverview.Settlement(a.heldPoints(), a.unreconciledRuns()),
                new AdminOverview.Quality(a.failedResultsLast24h(), a.warningResultsLast24h()),
                List.of(
                        new AdminOverview.ServiceHealth("helix-api", "UP", null),
                        gatewayHealth(),
                        new AdminOverview.ServiceHealth("qwe-worker", "UNKNOWN", "心跳数据尚未接入")));
    }

    private AdminOverview.ServiceHealth gatewayHealth() {
        GatewayOperationsSummary summary;
        if (gatewayOperationsClient == null) {
            summary = GatewayOperationsSummary.unknown("心跳数据尚未接入");
        } else {
            try {
                summary = gatewayOperationsClient.fetch();
            } catch (RuntimeException exception) {
                summary = GatewayOperationsSummary.unknown("Gateway 状态查询失败");
            }
        }
        return new AdminOverview.ServiceHealth(
                "execution-gateway", summary.status(), summary.reason(), summary.queuedTasks(),
                summary.runningTasks(), summary.failedTasksLast24h());
    }
}
