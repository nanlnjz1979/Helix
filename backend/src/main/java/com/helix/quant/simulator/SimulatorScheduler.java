package com.helix.quant.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "helix.simulator.scheduler", name = "enabled", havingValue = "true")
public class SimulatorScheduler {
    private static final Logger log = LoggerFactory.getLogger(SimulatorScheduler.class);

    private final SimulatorSessionRepository sessions;
    private final SimulatorAdvanceService advances;
    private final SimulatorDayAdvanceRepository advanceRepository;
    private final SimulatorCatchUpJobRepository catchUpJobs;
    private final int batchSize;

    public SimulatorScheduler(SimulatorSessionRepository sessions,
                              SimulatorAdvanceService advances,
                              SimulatorDayAdvanceRepository advanceRepository,
                              SimulatorCatchUpJobRepository catchUpJobs,
                              @Value("${helix.simulator.scheduler.batch-size:20}") int batchSize) {
        this.sessions = sessions;
        this.advances = advances;
        this.advanceRepository = advanceRepository;
        this.catchUpJobs = catchUpJobs;
        this.batchSize = Math.max(1, batchSize);
    }

    @Scheduled(fixedDelayString = "${helix.simulator.scheduler.poll-ms:60000}")
    public void advanceRunningSessions() {
        List<SimulatorSessionRecord> running = sessions.listByStatus("RUNNING", batchSize);
        for (SimulatorSessionRecord session : running) {
            try {
                if (catchUpJobs.hasActiveJob(session.id())) {
                    continue;
                }
                if (advanceRepository.findInFlight(session.id()).isPresent()) {
                    continue;
                }
                advances.requestAdvanceForSession(session, null);
            } catch (SimulatorValidationException | SimulatorAdvanceInFlightException exception) {
                log.debug("skip auto-advance for {}: {}", session.id(), exception.getMessage());
            } catch (RuntimeException exception) {
                log.warn("auto-advance failed for {}: {}", session.id(), exception.getMessage());
            }
        }
    }
}
