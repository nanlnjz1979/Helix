package com.helix.quant.simulator;

import com.helix.quant.backtest.ExecutionGatewaySubmission;

import java.util.Map;

public interface SimulatorGatewayClient {
    ExecutionGatewaySubmission submitSimDay(String advanceId, Map<String, Object> simDaySpec, String idempotencyKey);
}
