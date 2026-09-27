package com.helix.quant.backtest;

public record ExecutionGatewaySubmission(String gatewayRequestId, String celeryTaskId, String queueName) {
    public ExecutionGatewaySubmission {
        if (gatewayRequestId == null || gatewayRequestId.isBlank()) {
            throw new IllegalArgumentException("Gateway requestId 不能为空");
        }
        if (celeryTaskId == null || celeryTaskId.isBlank()) {
            throw new IllegalArgumentException("Celery taskId 不能为空");
        }
        queueName = queueName == null || queueName.isBlank() ? null : queueName;
    }
}
