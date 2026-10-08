package com.helix.quant.simulator;

import com.helix.quant.backtest.ExecutionGatewaySubmission;

import java.util.Map;

/**
 * 模拟单日执行网关客户端：把 SimDaySpec 提交给 Execution Gateway 异步执行。
 *
 * <p>实现按配置二选一：{@link HttpSimulatorGatewayClient}（真实 HTTP）或
 * {@link UnavailableSimulatorGatewayClient}（网关未配置时的占位）。</p>
 */
public interface SimulatorGatewayClient {
    /**
     * 提交一个交易日的模拟执行。
     *
     * @param advanceId 推进 ID，用作幂等与追踪标识
     * @param simDaySpec 单日执行规格（SimDaySpec）
     * @param idempotencyKey 幂等键，Gateway 侧据此去重
     * @return 提交结果，含 Gateway 请求 ID 与异步任务 ID
     */
    ExecutionGatewaySubmission submitSimDay(String advanceId, Map<String, Object> simDaySpec, String idempotencyKey);
}
