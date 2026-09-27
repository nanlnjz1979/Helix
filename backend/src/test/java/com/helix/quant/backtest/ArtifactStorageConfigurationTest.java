package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArtifactStorageConfigurationTest {
    private final ArtifactStorageConfiguration configuration = new ArtifactStorageConfiguration();

    @Test
    void keepsUnavailableStorageAsTheDefaultWhenDisabled() {
        ArtifactStoragePort storage = configuration.artifactStorage(
                new ArtifactStorageProperties(false, null, "", "", "", "", true, Duration.ofSeconds(2), 1024));

        assertThat(storage).isInstanceOf(UnavailableArtifactStorage.class);
    }

    @Test
    void createsS3StorageOnlyForCompleteEnabledConfiguration() {
        ArtifactStoragePort storage = configuration.artifactStorage(
                new ArtifactStorageProperties(true, URI.create("http://127.0.0.1:9000"), "helix", "us-east-1",
                        "access", "secret", true, Duration.ofSeconds(2), 1024));

        assertThat(storage).isInstanceOf(S3ArtifactStorage.class);
    }

    @Test
    void rejectsIncompleteEnabledConfiguration() {
        assertThatThrownBy(() -> configuration.artifactStorage(
                new ArtifactStorageProperties(true, null, "helix", "us-east-1", "access", "secret", true,
                        Duration.ofSeconds(2), 1024)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("artifact storage");
    }
}
