package com.helix.quant.simulator;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 未配置 Execution Gateway 时的占位实现。
 *
 * <p>当 {@code helix.execution.gateway.enabled} 非 {@code true}（含缺省）时装配。任何调用都抛
 * {@link IllegalStateException}，使上层在网关缺失时快速失败而非静默降级。</p>
 */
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
