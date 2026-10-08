package com.helix.quant.simulator;

/**
 * 目标模拟资源不存在或不属于当前用户。
 *
 * <p>越权访问（资源存在但 owner 不匹配）同样按“不存在”处理，避免泄露资源存在性；
 * 由 {@link SimulatorExceptionHandler} 映射为 404 {@code SIMULATOR_NOT_FOUND}。</p>
 */
public class SimulatorNotFoundException extends RuntimeException {
    public SimulatorNotFoundException(String id) {
        super("模拟资源不存在: " + id);
    }
}
