package com.helix.quant.backtest;

import java.util.Optional;

public interface ArtifactStoragePort extends AutoCloseable {
    Optional<ArtifactContent> read(BacktestArtifact artifact);

    @Override
    default void close() {
    }
}
