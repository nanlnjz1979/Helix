package com.helix.quant.backtest;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties(prefix = "helix.artifact-storage")
public record ArtifactStorageProperties(
        boolean enabled,
        URI endpoint,
        String bucket,
        String region,
        String accessKey,
        String secretKey,
        boolean pathStyle,
        Duration timeout,
        long maxBytes
) {
    public void requireComplete() {
        if (!enabled) return;
        if (endpoint == null || endpoint.toString().isBlank()
                || bucket == null || bucket.isBlank()
                || region == null || region.isBlank()
                || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank()
                || timeout == null || timeout.isZero() || timeout.isNegative()
                || maxBytes <= 0 || maxBytes > Integer.MAX_VALUE) {
            throw new IllegalStateException("artifact storage configuration is incomplete");
        }
    }
}
