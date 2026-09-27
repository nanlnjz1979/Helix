package com.helix.quant.backtest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ArtifactStorageProperties.class)
public class ArtifactStorageConfiguration {
    @Bean(destroyMethod = "close")
    public ArtifactStoragePort artifactStorage(ArtifactStorageProperties properties) {
        if (!properties.enabled()) return new UnavailableArtifactStorage();
        return new S3ArtifactStorage(S3ArtifactStorage.createClient(properties), properties);
    }
}
