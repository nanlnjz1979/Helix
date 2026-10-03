package com.helix.quant.simulator;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@ConditionalOnProperty(
        prefix = "helix.execution.gateway",
        name = "enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class UnavailableSimulatorGatewayClient implements SimulatorGatewayClient {
    @Override
    public com.helix.quant.backtest.ExecutionGatewaySubmission submitSimDay(
            String advanceId, Map<String, Object> simDaySpec, String idempotencyKey) {
        throw new IllegalStateException("Execution Gateway 尚未配置");
    }
}
