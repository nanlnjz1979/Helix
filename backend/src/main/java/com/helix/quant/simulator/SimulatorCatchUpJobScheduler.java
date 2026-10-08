package com.helix.quant.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * catch-up 任务的后台驱动器：按固定间隔（默认 1500ms）认领并推进一步。
 *
 * <p>仅在 {@code helix.simulator.catch-up-jobs.enabled=true} 时装配；单次异常被吞掉并记 warn，
 * 不影响后续轮询。</p>
 */
@Component
@ConditionalOnProperty(prefix = "helix.simulator.catch-up-jobs", name = "enabled", havingValue = "true")
public class SimulatorCatchUpJobScheduler {
    private static final Logger log = LoggerFactory.getLogger(SimulatorCatchUpJobScheduler.class);

    private final SimulatorCatchUpJobService jobs;

    public SimulatorCatchUpJobScheduler(SimulatorCatchUpJobService jobs) {
        this.jobs = jobs;
    }

    // 每次轮询尝试认领并推进一个任务的一天；异常不中断后续调度
    @Scheduled(fixedDelayString = "${helix.simulator.catch-up-jobs.poll-ms:1500}")
    public void advanceOneCatchUpDay() {
        try {
            jobs.advanceOneJobPass();
        } catch (RuntimeException exception) {
            log.warn("catch-up job pass failed: {}", exception.getMessage());
        }
    }
}
