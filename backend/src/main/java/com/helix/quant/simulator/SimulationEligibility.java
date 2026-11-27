package com.helix.quant.simulator;

import java.util.List;
import java.util.Map;

/**
 * 一次来源回测的模拟资格。UI 只需要看 eligible 与 blockers，不需要自己理解能力字段。
 */
public record SimulationEligibility(
        String runId,
        boolean eligible,
        String runStatus,
        String stateOwnership,
        List<Map<String, Object>> blockers,
        Map<String, Object> capabilities) {

    public SimulationEligibility {
        blockers = blockers == null ? List.of() : List.copyOf(blockers);
    }
}
