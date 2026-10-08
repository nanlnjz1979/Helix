package com.helix.quant.simulator;

/**
 * 同一会话已存在进行中（QUEUED/RUNNING）的日推进，拒绝重复提交。
 *
 * <p>由 {@link SimulatorExceptionHandler} 映射为 409 {@code ADVANCE_IN_FLIGHT}。</p>
 */
public class SimulatorAdvanceInFlightException extends RuntimeException {
    public SimulatorAdvanceInFlightException(String sessionId) {
        super("会话已有进行中的日推进: " + sessionId);
    }
}
