package com.helix.quant.simulator;

/**
 * 创建 catch-up 任务的响应。
 *
 * @param requestedDays 计划推进的交易日数（= plannedDates 大小）
 * @param completedDays 已完成日数（新建任务时为 0）
 */
public record SimulatorCatchUpJobCreateResponse(
        String jobId,
        String status,
        int requestedDays,
        int completedDays) {

    /** 由任务记录构造响应。 */
    public static SimulatorCatchUpJobCreateResponse from(SimulatorCatchUpJobRecord job) {
        return new SimulatorCatchUpJobCreateResponse(
                job.id(), job.status(), job.plannedDates().size(), job.completedDays());
    }
}
