package com.helix.quant.backtest;

import java.util.Optional;

/** Artifact 存储未配置时的占位实现：任何读取都返回空，由上层据此给出不可用提示。 */
public class UnavailableArtifactStorage implements ArtifactStoragePort {
    @Override
    public Optional<ArtifactContent> read(BacktestArtifact artifact) {
        return Optional.empty();
    }
}
