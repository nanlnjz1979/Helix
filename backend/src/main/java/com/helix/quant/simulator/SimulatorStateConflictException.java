package com.helix.quant.simulator;

public class SimulatorStateConflictException extends RuntimeException {
    public SimulatorStateConflictException(String advanceId) {
        super("模拟推进状态版本冲突: " + advanceId);
    }
}
