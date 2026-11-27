package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ExecutionGatewayHarnessIntegrationTest {
    private static final String CONTRACT_KEY = System.getenv().getOrDefault("HELIX_GATEWAY_HARNESS_SECRET", "local-contract-key");
    private Process harnessProcess;
    private int port;

    @BeforeEach
    void startHarness() throws Exception {
        port = findFreePort();
        Path script = Path.of("../tests/execution-gateway-harness.mjs").toAbsolutePath().normalize();
        harnessProcess = startProcess(script, new HashMap<>(System.getenv()));
        awaitReady();
    }

    @AfterEach
    void stopHarness() throws InterruptedException {
        if (harnessProcess == null) return;
        harnessProcess.destroy();
        if (!harnessProcess.waitFor(3, TimeUnit.SECONDS)) harnessProcess.destroyForcibly();
    }

    @Test
    void publishesToRealHarnessAndReceivesTaskCorrelation() {
        ExecutionGatewaySubmission submission = client().publish(event("obx_real_1", "bt_real_1"));

        assertThat(submission.gatewayRequestId()).isEqualTo("gw_bt_real_1");
        assertThat(submission.celeryTaskId()).isEqualTo("celery_bt_real_1");
        assertThat(submission.queueName()).isEqualTo("backtest");
    }

    @Test
    void retriesARealInjectedGatewayFailureAndPublishesOnTheSameIdempotencyKey() {
        restartHarnessWithFailureInjection();
        OutboxEvent event = event("obx_real_retry", "bt_real_retry");
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        BacktestRunRepository runs = mock(BacktestRunRepository.class);
        when(repository.claimPending(10)).thenReturn(List.of(event), List.of(event));
        OutboxPublisherService publisher = new OutboxPublisherService(repository, client(), runs, 3);

        assertThat(publisher.publishBatch(10)).isZero();
        verify(repository).markRetry(
                eq("obx_real_retry"),
                argThat(message -> message.startsWith("Execution Gateway returned HTTP 503")
                        && message.contains("GATEWAY_INJECTED_FAILURE")),
                eq(30));
        verify(runs, never()).markQueued(anyString(), any());
        verify(repository, never()).markPublished(anyString(), any());

        assertThat(publisher.publishBatch(10)).isEqualTo(1);
        verify(runs).markQueued(eq("bt_real_retry"), argThat(value -> value.gatewayRequestId().equals("gw_bt_real_retry")));
        verify(repository).markPublished(eq("obx_real_retry"), argThat(value -> value.celeryTaskId().equals("celery_bt_real_retry")));
    }

    private HttpExecutionGatewayClient client() {
        return new HttpExecutionGatewayClient(
                URI.create("http://127.0.0.1:" + port),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                Duration.ofSeconds(2), CONTRACT_KEY, new ObjectMapper().findAndRegisterModules());
    }

    private void restartHarnessWithFailureInjection() {
        stopHarnessUnchecked();
        port = findFreePort();
        Path script = Path.of("../tests/execution-gateway-harness.mjs").toAbsolutePath().normalize();
        harnessProcess = startProcess(script, Map.of(
                "HELIX_GATEWAY_HARNESS_PORT", Integer.toString(port),
                "HELIX_GATEWAY_HARNESS_SECRET", CONTRACT_KEY,
                "HELIX_GATEWAY_HARNESS_FAIL_FIRST", "1"));
        awaitReady();
    }

    private Process startProcess(Path script, Map<String, String> inheritedEnvironment) {
        try {
            ProcessBuilder builder = new ProcessBuilder("node", script.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.environment().putAll(inheritedEnvironment);
            builder.environment().put("HELIX_GATEWAY_HARNESS_PORT", Integer.toString(port));
            builder.environment().put("HELIX_GATEWAY_HARNESS_SECRET", CONTRACT_KEY);
            return builder.start();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to start local Gateway Harness", exception);
        }
    }

    private void awaitReady() {
        HttpClient http = HttpClient.newHttpClient();
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            try {
                HttpResponse<String> response = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/health")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) return;
            } catch (IOException | InterruptedException exception) {
                if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Gateway Harness", exception);
            }
        }
        throw new IllegalStateException("Gateway Harness readiness timeout");
    }

    private void stopHarnessUnchecked() {
        try {
            stopHarness();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping Gateway Harness", exception);
        }
    }

    private static int findFreePort() {
        try (var socket = new java.net.ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", 0));
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to find a local test port", exception);
        }
    }

    private static OutboxEvent event(String eventId, String runId) {
        String code = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        return new OutboxEvent(eventId, "backtest_run", runId, "BACKTEST_SUBMIT_REQUESTED", Map.of(
                "strategyVersionId", "sv_1",
                "strategyCode", code,
                "strategyCodeHash", "sha256:" + sha256(code),
                "strategyEntryPoint", "qwesdk_callback_v1",
                "parameters", Map.of("shortWindow", 5),
                "symbols", List.of("000001.SZ"),
                "dataset", Map.of("id", "sample", "version", "1", "manifestHash", "sha256:dataset",
                        "adjustmentMode", "qfq", "frequency", "daily",
                        "sourceRef", "dataset://sample/1")),
                OffsetDateTime.of(2026, 8, 16, 5, 0, 0, 0, ZoneOffset.UTC), 1);
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
