package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface BacktestPositionRepository {
    Optional<BacktestPositionSnapshot> findSnapshot(String runId, String ownerId, LocalDate date);

    default boolean hasSnapshots(String runId) {
        return false;
    }

    default void replaceForRun(String runId, String ownerId, List<BacktestPositionDetail> items) {
        // Optional for deployments that have not enabled normalized detail persistence yet.
    }
}
