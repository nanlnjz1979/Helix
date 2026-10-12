package com.helix.quant.admin;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 运营总览聚合视图（管理员看板数据）。
 *
 * @param generatedAt 快照生成时间（UTC）
 * @param runs        回测运行统计
 * @param outbox      事件外发表统计
 * @param settlement  积分结算统计
 * @param quality     结果质量统计
 * @param services    依赖服务健康列表
 */
public record AdminOverview(
        OffsetDateTime generatedAt,
        Runs runs,
        Outbox outbox,
        Settlement settlement,
        Quality quality,
        List<ServiceHealth> services) {

    /** 运行统计：total 总数、queueWaiting 排队中数（created/submitting/queued）、statusCounts 各状态计数、近 24h 失败/超时数。 */
    public record Runs(long total, long queueWaiting, Map<String, Long> statusCounts,
                       long failedLast24h, long timedOutLast24h) { }

    /** 外发表统计：pending/failed 数量，以及最老的 pending 事件时间（无则为 null）。 */
    public record Outbox(long pending, long failed, OffsetDateTime oldestPendingAt) { }

    /** 结算统计：heldPoints 冻结积分总额、unreconciledRuns 未对账的终态运行数。 */
    public record Settlement(BigDecimal heldPoints, long unreconciledRuns) { }

    /** 结果质量：近 24h 失败/告警结果数。 */
    public record Quality(long failedResultsLast24h, long warningResultsLast24h) { }

    /**
     * 服务健康：name/status/reason；任务计数为 null 表示该来源未提供（不可当作 0）。
     *
     * <p>{@code instrumented} 区分两种 UNKNOWN：「已接入心跳但这次探测不到」与「从未接入心跳」。
     * 后者（例如尚未接入心跳的 qwe-worker）会一直是 UNKNOWN，若据此告警就会变成一条永远消不掉的提示，
     * 让整页脱敏——所以它只作为状态展示，不参与告警。</p>
     */
    public record ServiceHealth(String name, String status, String reason, boolean instrumented,
                                Long queuedTasks, Long runningTasks, Long failedTasksLast24h) {
        /** 便捷构造：仅提供状态、无任务计数（默认已接入心跳）。 */
        public ServiceHealth(String name, String status, String reason) {
            this(name, status, reason, true, null, null, null);
        }

        /** 从未接入心跳的依赖：状态固定 UNKNOWN，且不参与告警。 */
        public static ServiceHealth notInstrumented(String name, String reason) {
            return new ServiceHealth(name, "UNKNOWN", reason, false, null, null, null);
        }
    }
}
