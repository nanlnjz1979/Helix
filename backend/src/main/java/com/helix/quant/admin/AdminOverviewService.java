package com.helix.quant.admin;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 运营总览服务：汇总数据库聚合指标，并尽力探测执行网关健康。
 *
 * <p>网关健康探测为"尽力而为"：网关未配置或查询失败时降级为 UNKNOWN，不影响总览其余部分。
 * qwe-worker 心跳尚未接入，固定返回 UNKNOWN。
 * 多个构造重载用于注入可选网关客户端与可替换的 {@link Clock}（便于测试固定时间）。
 */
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

    /** 以当前时钟时间生成总览。 */
    public AdminOverview get() {
        return get(OffsetDateTime.now(clock));
    }

    /** 以指定基准时间生成总览（包级可见，供测试固定时间）。 */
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
                        AdminOverview.ServiceHealth.notInstrumented("qwe-worker", "心跳数据尚未接入")));
    }

    /** 探测执行网关健康；未接入或异常时降级为 UNKNOWN，绝不抛出。 */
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
                "execution-gateway", summary.status(), summary.reason(), true,
                summary.queuedTasks(), summary.runningTasks(), summary.failedTasksLast24h());
    }
}
