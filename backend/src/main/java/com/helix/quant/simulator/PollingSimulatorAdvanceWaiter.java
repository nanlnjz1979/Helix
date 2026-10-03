package com.helix.quant.simulator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class PollingSimulatorAdvanceWaiter implements SimulatorAdvanceWaiter {
    private final SimulatorDayAdvanceRepository advances;
    private final Duration pollInterval;

    @Autowired
    public PollingSimulatorAdvanceWaiter(SimulatorDayAdvanceRepository advances) {
        this(advances, Duration.ofMillis(250));
    }

    public PollingSimulatorAdvanceWaiter(SimulatorDayAdvanceRepository advances, Duration pollInterval) {
        this.advances = advances;
        this.pollInterval = pollInterval == null ? Duration.ofMillis(250) : pollInterval;
    }

    @Override
    public SimulatorDayAdvanceRecord awaitTerminal(String advanceId, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout == null ? Duration.ofSeconds(60) : timeout);
        while (true) {
            SimulatorDayAdvanceRecord current = advances.findById(advanceId)
                    .orElseThrow(() -> new SimulatorNotFoundException(advanceId));
            String status = current.status() == null ? "" : current.status().toUpperCase();
            if ("SUCCEEDED".equals(status) || "FAILED".equals(status) || "CANCELLED".equals(status)) {
                return current;
            }
            if (Instant.now().isAfter(deadline)) {
                throw new SimulatorValidationException("等待日推进超时: " + advanceId);
            }
            try {
                Thread.sleep(pollInterval.toMillis());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new SimulatorValidationException("等待日推进被中断: " + advanceId);
            }
        }
    }
}
