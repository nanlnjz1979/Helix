package com.helix.quant.backtest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** 周期性触发回测 Watchdog；单个运行失败不会阻断同批其他运行。 */
@Component
public class BacktestWatchdogScheduler {
    private static final Logger log = LoggerFactory.getLogger(BacktestWatchdogScheduler.class);
    private final BacktestWatchdogService watchdog;

    public BacktestWatchdogScheduler(BacktestWatchdogService watchdog) {
        this.watchdog = watchdog;
    }

    @Scheduled(initialDelayString = "${helix.backtest.watchdog.initial-delay-ms:60000}",
            fixedDelayString = "${helix.backtest.watchdog.poll-ms:60000}")
    public void recoverStaleRuns() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (BacktestWatchdogCandidate candidate : watchdog.findCandidates(now)) {
            try {
                watchdog.recover(candidate.runId(), now);
            } catch (RuntimeException exception) {
                log.warn("backtest watchdog failed for {}: {}", candidate.runId(), exception.getMessage());
            }
        }
    }
}
