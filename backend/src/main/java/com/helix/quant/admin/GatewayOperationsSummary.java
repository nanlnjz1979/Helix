package com.helix.quant.admin;

/**
 * 执行网关运维状态摘要。
 *
 * @param status  UP / DOWN / DISABLED / UNKNOWN；UNKNOWN 不得视为 UP
 * @param reason  非 UP 时的说明；UP 时为 null
 * @param queuedTasks / runningTasks / failedTasksLast24h 仅在 UP 时有值，其余为 null
 */
public record GatewayOperationsSummary(
        String status,
        String reason,
        Long queuedTasks,
        Long runningTasks,
        Long failedTasksLast24h) {

    /** 网关功能已关闭（未启用）。 */
    public static GatewayOperationsSummary disabled() {
        return new GatewayOperationsSummary("DISABLED", "Gateway 已关闭", null, null, null);
    }

    /** 网关不可达或返回错误。 */
    public static GatewayOperationsSummary down(String reason) {
        return new GatewayOperationsSummary("DOWN", reason, null, null, null);
    }

    /** 网关状态未知（未接入/响应格式无效/查询失败）；调用方不应将其当作可用。 */
    public static GatewayOperationsSummary unknown(String reason) {
        return new GatewayOperationsSummary("UNKNOWN", reason, null, null, null);
    }

    /** 网关正常，携带任务计数。 */
    public static GatewayOperationsSummary up(long queuedTasks, long runningTasks, long failedTasksLast24h) {
        return new GatewayOperationsSummary("UP", null, queuedTasks, runningTasks, failedTasksLast24h);
    }
}
