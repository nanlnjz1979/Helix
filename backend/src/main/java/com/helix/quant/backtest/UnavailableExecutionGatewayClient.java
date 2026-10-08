package com.helix.quant.backtest;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * 执行网关未启用时的占位实现：当 {@code helix.execution.gateway.enabled} 非 true（或缺失）时装配。
 * 任何调用直接抛异常，确保未配置网关时提交/取消不会被静默忽略。
 */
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
