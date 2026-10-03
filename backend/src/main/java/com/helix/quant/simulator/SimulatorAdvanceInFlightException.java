package com.helix.quant.simulator;

public class SimulatorAdvanceInFlightException extends RuntimeException {
    public SimulatorAdvanceInFlightException(String sessionId) {
        super("会话已有进行中的日推进: " + sessionId);
    }
}
