package com.helix.quant.simulator;

import java.time.Duration;

/** Polls an advance until it reaches a terminal status. */
@FunctionalInterface
public interface SimulatorAdvanceWaiter {
    SimulatorDayAdvanceRecord awaitTerminal(String advanceId, Duration timeout);
}
