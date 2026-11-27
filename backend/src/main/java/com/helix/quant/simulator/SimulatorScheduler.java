package com.helix.quant.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 自动推进调度器：定期为 RUNNING 会话提交下一交易日的推进。
 *
 * <p>仅在 {@code helix.simulator.scheduler.enabled=true} 时装配。单次轮询最多处理 batchSize 个会话，
 * 跳过有活跃 catch-up 任务或已有进行中推进的会话，避免与手动/catch-up 路径重复提交。</p>
 */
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

    // 轮询 RUNNING 会话并尝试推进一天；单会话失败不影响其余会话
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
            } catch (SimulatorTradingCalendarException exception) {
                // 日历不可用/超覆盖/投影区：跳过该会话，不生成推进记录，下轮重试。
                log.debug("skip auto-advance for {} (calendar): {}", session.id(), exception.getMessage());
            } catch (RuntimeException exception) {
                log.warn("auto-advance failed for {}: {}", session.id(), exception.getMessage());
            }
        }
    }
}
