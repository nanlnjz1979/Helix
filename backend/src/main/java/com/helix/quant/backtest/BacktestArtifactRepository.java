package com.helix.quant.backtest;

import java.util.List;
import java.util.Optional;

public interface BacktestArtifactRepository {
    boolean saveIfAbsent(BacktestArtifact artifact);
    Optional<BacktestArtifact> findByRunAndName(String runId, String name);
    List<BacktestArtifact> findByRun(String runId);
}
