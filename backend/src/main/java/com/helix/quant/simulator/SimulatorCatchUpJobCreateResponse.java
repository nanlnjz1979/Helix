package com.helix.quant.simulator;

public record SimulatorCatchUpJobCreateResponse(
        String jobId,
        String status,
        int requestedDays,
        int completedDays) {

    public static SimulatorCatchUpJobCreateResponse from(SimulatorCatchUpJobRecord job) {
        return new SimulatorCatchUpJobCreateResponse(
                job.id(), job.status(), job.plannedDates().size(), job.completedDays());
    }
}
