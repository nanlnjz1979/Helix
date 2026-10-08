package com.helix.quant.admin;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

/** 运营总览的聚合数据读取端口。 */
public interface AdminOverviewRepository {
    /** 以 now 为基准时间点加载全部聚合指标。 */
    Aggregates load(OffsetDateTime now);

    /** 各聚合指标的原始数值（字段含义见 {@link AdminOverview} 各嵌套记录的注释）。 */
    record Aggregates(long totalRuns, long queueWaiting, Map<String, Long> statusCounts,
                      long failedLast24h, long timedOutLast24h,
                      long pendingOutbox, long failedOutbox, OffsetDateTime oldestPendingAt,
                      BigDecimal heldPoints, long unreconciledRuns,
                      long failedResultsLast24h, long warningResultsLast24h) { }
}
