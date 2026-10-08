package com.helix.quant.factor;

/** 网关提交结果：网关请求 ID、Celery 任务 ID（用于回调时校验任务关联）与队列名。 */
public record FactorGatewaySubmission(String gatewayRequestId, String celeryTaskId, String queueName) { }
