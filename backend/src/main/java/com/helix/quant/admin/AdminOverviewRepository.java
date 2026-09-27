package com.helix.quant.admin;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

public interface AdminOverviewRepository {
    Aggregates load(OffsetDateTime now);

    record Aggregates(long totalRuns, long queueWaiting, Map<String, Long> statusCounts,
                      long failedLast24h, long timedOutLast24h,
                      long pendingOutbox, long failedOutbox, OffsetDateTime oldestPendingAt,
                      BigDecimal heldPoints, long unreconciledRuns,
                      long failedResultsLast24h, long warningResultsLast24h) { }
}
