package com.helix.quant.admin;

public record GatewayOperationsSummary(
        String status,
        String reason,
        Long queuedTasks,
        Long runningTasks,
        Long failedTasksLast24h) {

    public static GatewayOperationsSummary disabled() {
        return new GatewayOperationsSummary("DISABLED", "Gateway 已关闭", null, null, null);
    }

    public static GatewayOperationsSummary down(String reason) {
        return new GatewayOperationsSummary("DOWN", reason, null, null, null);
    }

    public static GatewayOperationsSummary unknown(String reason) {
        return new GatewayOperationsSummary("UNKNOWN", reason, null, null, null);
    }

    public static GatewayOperationsSummary up(long queuedTasks, long runningTasks, long failedTasksLast24h) {
        return new GatewayOperationsSummary("UP", null, queuedTasks, runningTasks, failedTasksLast24h);
    }
}
