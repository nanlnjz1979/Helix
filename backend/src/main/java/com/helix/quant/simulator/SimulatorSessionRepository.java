package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface SimulatorSessionRepository {
    Optional<SimulatorSessionRecord> findById(String sessionId);

    Optional<SimulatorSessionRecord> findByIdForUpdate(String sessionId);

    Optional<SimulatorSessionRecord> findByIdForOwner(String sessionId, String ownerId);

    List<SimulatorSessionRecord> listByOwner(String ownerId, int limit);

    List<SimulatorSessionRecord> listByStatus(String status, int limit);

    SimulatorSessionRecord insert(SimulatorSessionRecord session);

    boolean updatePortfolioState(String sessionId, long expectedVersion, Map<String, Object> portfolioState,
                                 LocalDate asofDate, long nextVersion);

    boolean updateStatus(String sessionId, String ownerId, String fromStatus, String toStatus);

    boolean updateStatus(String sessionId, String ownerId, String toStatus);
}
