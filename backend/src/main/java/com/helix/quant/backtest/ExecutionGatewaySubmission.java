package com.helix.quant.backtest;

/**
 * 执行网关受理结果。gatewayRequestId 与 celeryTaskId 必填（构造器校验），queueName 可空（空串归一为 null）。
 */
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
