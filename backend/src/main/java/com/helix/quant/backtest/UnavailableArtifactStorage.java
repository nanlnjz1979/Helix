package com.helix.quant.backtest;

import java.util.Optional;

public class UnavailableArtifactStorage implements ArtifactStoragePort {
    @Override
    public Optional<ArtifactContent> read(BacktestArtifact artifact) {
        return Optional.empty();
    }
}
