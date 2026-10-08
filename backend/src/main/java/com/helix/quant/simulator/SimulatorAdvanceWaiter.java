package com.helix.quant.simulator;

import java.time.Duration;

/** Polls an advance until it reaches a terminal status. */
@FunctionalInterface
public interface SimulatorAdvanceWaiter {
    /**
     * 阻塞等待推进进入终态（SUCCEEDED / FAILED / CANCELLED）。
     *
     * @param advanceId 推进 ID
     * @param timeout 最长等待时长；为空时由实现取默认值
     * @return 处于终态的推进记录
     * @throws SimulatorNotFoundException 推进不存在
     * @throws SimulatorValidationException 等待超时或被中断
     */
    SimulatorDayAdvanceRecord awaitTerminal(String advanceId, Duration timeout);
}
