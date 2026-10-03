package com.helix.quant.simulator;

public class SimulatorNotFoundException extends RuntimeException {
    public SimulatorNotFoundException(String id) {
        super("模拟资源不存在: " + id);
    }
}
