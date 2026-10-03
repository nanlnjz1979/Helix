package com.helix.quant.simulator;

import java.util.List;

public record SimulatorCatchUpResponse(
        String sessionId,
        int requestedDays,
        int completedDays,
        String stopReason,
        List<SimulatorAdvanceResponse> advances) {
}
