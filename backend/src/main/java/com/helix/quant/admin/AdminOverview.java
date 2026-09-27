package com.helix.quant.admin;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record AdminOverview(
        OffsetDateTime generatedAt,
        Runs runs,
        Outbox outbox,
        Settlement settlement,
        Quality quality,
        List<ServiceHealth> services) {

    public record Runs(long total, long queueWaiting, Map<String, Long> statusCounts,
                       long failedLast24h, long timedOutLast24h) { }

    public record Outbox(long pending, long failed, OffsetDateTime oldestPendingAt) { }

    public record Settlement(BigDecimal heldPoints, long unreconciledRuns) { }

    public record Quality(long failedResultsLast24h, long warningResultsLast24h) { }

    public record ServiceHealth(String name, String status, String reason,
                                Long queuedTasks, Long runningTasks, Long failedTasksLast24h) {
        public ServiceHealth(String name, String status, String reason) {
            this(name, status, reason, null, null, null);
        }
    }
}
