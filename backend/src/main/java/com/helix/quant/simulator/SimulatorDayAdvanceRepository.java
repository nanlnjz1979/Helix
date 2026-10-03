package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface SimulatorDayAdvanceRepository {
    Optional<SimulatorDayAdvanceRecord> findById(String advanceId);

    Optional<SimulatorDayAdvanceRecord> findByIdForSession(String sessionId, String advanceId);

    Optional<SimulatorDayAdvanceRecord> findSucceeded(String sessionId, LocalDate tradeDate);

    Optional<SimulatorDayAdvanceRecord> findBySessionAndTradeDate(String sessionId, LocalDate tradeDate);

    Optional<SimulatorDayAdvanceRecord> findInFlight(String sessionId);

    List<SimulatorDayAdvanceRecord> listBySession(String sessionId, int offset, int limit);

    SimulatorDayAdvanceRecord insert(SimulatorDayAdvanceRecord advance);

    SimulatorDayAdvanceRecord requeueFailed(String advanceId, Map<String, Object> request,
                                            long portfolioStateVersionBefore);

    void attachGateway(String advanceId, String gatewayRequestId, String celeryTaskId);

    void markRunning(String advanceId);

    void markSucceeded(String advanceId, long versionAfter, Map<String, Object> resultSummary);

    void markFailed(String advanceId, String errorCode, Map<String, Object> resultSummary);

    boolean alreadySucceeded(String advanceId);
}
