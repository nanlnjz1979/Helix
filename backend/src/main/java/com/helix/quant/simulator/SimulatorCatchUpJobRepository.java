package com.helix.quant.simulator;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;

public interface SimulatorCatchUpJobRepository {
    SimulatorCatchUpJobRecord insert(SimulatorCatchUpJobRecord job);

    Optional<SimulatorCatchUpJobRecord> findByIdForSession(String sessionId, String jobId);

    Optional<SimulatorCatchUpJobRecord> findActiveBySession(String sessionId);

    Optional<SimulatorCatchUpJobRecord> claimNext(String claimToken, Duration lease);

    boolean attachAdvance(String jobId, String claimToken, LocalDate tradeDate, String advanceId);

    int completeAdvance(String advanceId, String sessionStatus);

    int failAdvance(String advanceId, String stopReason);

    int finish(String jobId, String claimToken, String status, String stopReason);

    void releaseClaim(String jobId, String claimToken);

    boolean hasActiveJob(String sessionId);
}
