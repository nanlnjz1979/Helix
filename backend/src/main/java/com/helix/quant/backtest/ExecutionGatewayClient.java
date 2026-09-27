package com.helix.quant.backtest;

public interface ExecutionGatewayClient {
    ExecutionGatewaySubmission publish(OutboxEvent event);

    void cancel(String runId);
}
