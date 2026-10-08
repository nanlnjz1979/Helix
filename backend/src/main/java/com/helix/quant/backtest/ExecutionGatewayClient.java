package com.helix.quant.backtest;

/**
 * 执行网关客户端端口：把 Outbox 事件投递为回测任务，以及请求取消。
 *
 * <p>{@code publish} 将 RunSpec 提交给 Gateway，成功返回任务关联信息（gatewayRequestId/celeryTaskId/queueName）；
 * 调用方以事件 eventId 作请求幂等键、以 aggregateId(runId) 作业务幂等键。失败须抛异常，交由 Outbox 重试。
 * 实现见 {@link HttpExecutionGatewayClient}（HMAC 签名 + HTTP）与 {@link UnavailableExecutionGatewayClient}（未启用占位）。
 */
public interface ExecutionGatewayClient {
    ExecutionGatewaySubmission publish(OutboxEvent event);

    void cancel(String runId);
}
