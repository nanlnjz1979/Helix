package com.helix.quant.backtest;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class S3ArtifactStorageTest {
    private HttpServer server;
    private S3Client client;
    private byte[] objectBytes;
    private int responseStatus;
    private String responseContentType;

    @BeforeEach
    void setUp() throws IOException {
        objectBytes = "hello".getBytes(StandardCharsets.UTF_8);
        responseStatus = 200;
        responseContentType = "text/plain";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::serveObject);
        server.start();
        client = S3Client.builder()
                .endpointOverride(URI.create("http://127.0.0.1:" + server.getAddress().getPort()))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("access", "secret")))
                .forcePathStyle(true)
                .build();
    }

    @AfterEach
    void tearDown() {
        if (client != null) client.close();
        if (server != null) server.stop(0);
    }

    @Test
    void readsBytesFromPathStyleS3EndpointAndPreservesContentType() {
        S3ArtifactStorage storage = new S3ArtifactStorage(client, properties(1024));

        Optional<ArtifactContent> content = storage.read(artifact(objectBytes.length, sha256(objectBytes)));

        assertThat(content).isPresent();
        assertThat(content.orElseThrow().bytes()).containsExactly(objectBytes);
        assertThat(content.orElseThrow().contentType()).isEqualTo(MediaType.TEXT_PLAIN);
    }

    @Test
    void returnsUnavailableWhenObjectDoesNotExist() {
        responseStatus = 404;
        S3ArtifactStorage storage = new S3ArtifactStorage(client, properties(1024));

        assertThat(storage.read(artifact(objectBytes.length, sha256(objectBytes)))).isEmpty();
    }

    @Test
    void returnsUnavailableWhenSizeDoesNotMatchMetadata() {
        S3ArtifactStorage storage = new S3ArtifactStorage(client, properties(1024));

        assertThat(storage.read(artifact(objectBytes.length + 1L, sha256(objectBytes)))).isEmpty();
    }

    @Test
    void returnsUnavailableWhenChecksumDoesNotMatchMetadata() {
        S3ArtifactStorage storage = new S3ArtifactStorage(client, properties(1024));

        assertThat(storage.read(artifact(objectBytes.length, "sha256:" + "f".repeat(64)))).isEmpty();
    }

    @Test
    void returnsUnavailableWhenObjectExceedsConfiguredMaximum() {
        S3ArtifactStorage storage = new S3ArtifactStorage(client, properties(4));

        assertThat(storage.read(artifact(objectBytes.length, sha256(objectBytes)))).isEmpty();
    }

    private ArtifactStorageProperties properties(long maxBytes) {
        return new ArtifactStorageProperties(true,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "helix-artifacts", "us-east-1", "access", "secret", true,
                Duration.ofSeconds(2), maxBytes);
    }

    private BacktestArtifact artifact(long size, String checksum) {
        return new BacktestArtifact("art_1", "bt_1", "usr_1", "log", BacktestArtifactStatus.AVAILABLE,
                "runs/bt_1/log", "txt", "text/plain", size, checksum,
                OffsetDateTime.of(2026, 8, 15, 10, 0, 0, 0, ZoneOffset.UTC), null, null);
    }

    private void serveObject(HttpExchange exchange) throws IOException {
        byte[] response = responseStatus == 200 ? objectBytes : new byte[0];
        exchange.getResponseHeaders().set("Content-Type", responseContentType);
        exchange.sendResponseHeaders(responseStatus, response.length);
        try (var output = exchange.getResponseBody()) {
            output.write(response);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder();
            for (byte value : digest) hex.append(String.format("%02x", value));
            return "sha256:" + hex;
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
