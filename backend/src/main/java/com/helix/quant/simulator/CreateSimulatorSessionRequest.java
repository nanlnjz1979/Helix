package com.helix.quant.simulator;

import java.time.LocalDate;

public record CreateSimulatorSessionRequest(
        String sourceBacktestRunId,
        LocalDate startDate,
        String agreementVersion) {
}
