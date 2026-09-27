package com.helix.quant.backtest;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(
        prefix = "helix.execution.gateway",
        name = "enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class UnavailableExecutionGatewayClient implements ExecutionGatewayClient {
    @Override
    public ExecutionGatewaySubmission publish(OutboxEvent event) {
        throw new IllegalStateException("Execution Gateway 尚未配置");
    }

    @Override
    public void cancel(String runId) {
        throw new IllegalStateException("Execution Gateway 尚未配置");
    }
}
