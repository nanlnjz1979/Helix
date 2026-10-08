package com.helix.quant.simulator;

/**
 * 模拟会话/推进的乐观锁版本冲突。
 *
 * <p>当回调携带的 {@code expectedPortfolioStateVersion} 与库中当前版本不一致，
 * 或条件更新影响行数为 0 时抛出；由 {@link SimulatorExceptionHandler} 映射为 409 {@code STATE_CONFLICT}。</p>
 */
public class SimulatorStateConflictException extends RuntimeException {
    public SimulatorStateConflictException(String advanceId) {
        super("模拟推进状态版本冲突: " + advanceId);
    }
}
