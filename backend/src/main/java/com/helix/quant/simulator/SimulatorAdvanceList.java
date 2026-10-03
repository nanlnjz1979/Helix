package com.helix.quant.simulator;

import java.util.List;

public record SimulatorAdvanceList(
        List<SimulatorAdvanceResponse> items,
        int page,
        int pageSize,
        boolean hasNext) {
}
