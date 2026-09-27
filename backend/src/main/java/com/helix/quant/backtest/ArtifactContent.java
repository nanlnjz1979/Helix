package com.helix.quant.backtest;

import org.springframework.http.MediaType;

public record ArtifactContent(byte[] bytes, MediaType contentType) {
    public ArtifactContent {
        if (bytes == null || contentType == null) throw new IllegalArgumentException("artifact content is incomplete");
    }
}
