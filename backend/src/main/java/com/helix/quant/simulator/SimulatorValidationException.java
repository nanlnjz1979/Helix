package com.helix.quant.simulator;

/**
 * 模拟交易入参或状态不满足业务规则（如非 RUNNING 会话推进、tradeDate 超出上限等）。
 *
 * <p>由 {@link SimulatorExceptionHandler} 映射为 400 {@code SIMULATOR_VALIDATION_ERROR}。</p>
 */
public class SimulatorValidationException extends RuntimeException {
    public SimulatorValidationException(String message) {
        super(message);
    }
}
