package com.helix.quant.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "helix.simulator.catch-up-jobs", name = "enabled", havingValue = "true")
public class SimulatorCatchUpJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(SimulatorCatchUpJobScheduler.class);

    private final SimulatorCatchUpJobService jobs;

    public SimulatorCatchUpJobScheduler(SimulatorCatchUpJobService jobs) {
        this.jobs = jobs;
    }

    @Scheduled(fixedDelayString = "${helix.simulator.catch-up-jobs.poll-ms:1500}")
    public void advanceOneCatchUpDay() {
        try {
            jobs.advanceOneJobPass();
        } catch (RuntimeException exception) {
            log.warn("catch-up job pass failed: {}", exception.getMessage());
        }
    }
}
