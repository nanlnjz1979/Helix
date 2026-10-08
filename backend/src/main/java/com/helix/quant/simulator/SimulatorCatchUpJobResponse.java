package com.helix.quant.simulator;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** catch-up 任务状态查询响应。 */
public record SimulatorCatchUpJobResponse(
        String jobId,
        String status,
        int requestedDays,
        int completedDays,
        LocalDate currentTradeDate,
        String currentAdvanceId,
        String stopReason,
        OffsetDateTime updatedAt) {

    /** 由任务记录构造响应。 */
    public static SimulatorCatchUpJobResponse from(SimulatorCatchUpJobRecord job) {
        return new SimulatorCatchUpJobResponse(job.id(), job.status(), job.plannedDates().size(),
                job.completedDays(), job.currentTradeDate(), job.currentAdvanceId(), job.stopReason(), job.updatedAt());
    }
}
