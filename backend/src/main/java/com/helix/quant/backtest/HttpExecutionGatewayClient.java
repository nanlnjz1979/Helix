package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.security.MessageDigest;

@Component
@ConditionalOnProperty(
        prefix = "helix.execution.gateway",
        name = "enabled",
        havingValue = "true"
)
public class HttpExecutionGatewayClient implements ExecutionGatewayClient {
    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final String signingSecret;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public HttpExecutionGatewayClient(
            @Value("${helix.execution.gateway.base-url}") String baseUrl,
            @Value("${helix.execution.gateway.request-timeout-ms:5000}") long requestTimeoutMs,
            @Value("${helix.execution.gateway.signing-secret:${helix.execution.internal-signing-secret}}") String signingSecret,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)),
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(requestTimeoutMs)).build(),
                Duration.ofMillis(requestTimeoutMs), signingSecret, objectMapper);
    }

    public HttpExecutionGatewayClient(URI baseUri, HttpClient client, Duration requestTimeout,
                                      String signingSecret, ObjectMapper objectMapper) {
        this.baseUri = Objects.requireNonNull(baseUri, "baseUri");
        this.client = Objects.requireNonNull(client, "client");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        if (signingSecret == null || signingSecret.isBlank()) {
            throw new IllegalArgumentException("Gateway 签名密钥不能为空");
        }
        this.signingSecret = signingSecret;
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public ExecutionGatewaySubmission publish(OutboxEvent event) {
        String body = serializeRunSpec(event);
        String requestId = event.eventId();
        HttpRequest request = HttpRequest.newBuilder(runUri(event.aggregateId()))
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Request-Id", requestId)
                .header("X-Idempotency-Key", event.aggregateId())
                .header("X-Timestamp", OffsetDateTime.now(ZoneOffset.UTC).toString())
                .header("X-Payload-SHA256", "sha256:" + sha256(body))
                .header("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign(signingSecret, body))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Execution Gateway returned HTTP " + response.statusCode());
            }
            return parseSubmission(response.body());
        } catch (IOException exception) {
            throw new IllegalStateException("Execution Gateway request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execution Gateway request interrupted", exception);
        }
    }

    @Override
    public void cancel(String runId) {
        String body;
        try {
            body = objectMapper.writeValueAsString(Map.of("runId", runId));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("取消请求无法序列化", exception);
        }
        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve("v1/backtests/" + encodeRunId(runId) + "/cancel"))
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Request-Id", "cancel_" + runId)
                .header("X-Idempotency-Key", "cancel_" + runId)
                .header("X-Timestamp", OffsetDateTime.now(ZoneOffset.UTC).toString())
                .header("X-Payload-SHA256", "sha256:" + sha256(body))
                .header("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign(signingSecret, body))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Execution Gateway cancellation returned HTTP " + response.statusCode());
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Execution Gateway cancellation request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execution Gateway cancellation request interrupted", exception);
        }
    }

    private ExecutionGatewaySubmission parseSubmission(String responseBody) {
        try {
            var response = objectMapper.readTree(responseBody);
            if (response == null || !response.isObject()) {
                throw new IllegalStateException("Execution Gateway 响应不是 JSON 对象");
            }
            return new ExecutionGatewaySubmission(
                    response.path("gatewayRequestId").asText(null),
                    response.path("celeryTaskId").asText(null),
                    response.path("queueName").asText(null));
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IllegalStateException("Execution Gateway 响应缺少有效任务关联信息", exception);
        }
    }

    private String serializeRunSpec(OutboxEvent event) {
        Map<String, Object> runSpec = new LinkedHashMap<>();
        if (event.payload() != null) runSpec.putAll(event.payload());
        runSpec.put("schemaVersion", "1.0");
        runSpec.put("runId", event.aggregateId());
        runSpec.put("requestId", event.eventId());
        requireRunSpecField(runSpec, "strategyCode");
        requireRunSpecField(runSpec, "strategyCodeHash");
        requireRunSpecField(runSpec, "strategyEntryPoint");
        normalizeDataset(runSpec);
        normalizeSnapshot(runSpec, "costModel", "costModelVersionId");
        normalizeSnapshot(runSpec, "riskRuleSet", "riskRuleSetVersionId");
        runSpec.putIfAbsent("limits", defaultLimits());
        runSpec.putIfAbsent("runtime", Map.of("qwesdkVersion", "1.0.4"));
        try {
            return objectMapper.writeValueAsString(runSpec);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Execution Gateway RunSpec 无法序列化", exception);
        }
    }

    private void requireRunSpecField(Map<String, Object> runSpec, String field) {
        Object value = runSpec.get(field);
        if (value == null || (value instanceof String text && text.isBlank())) {
            throw new IllegalStateException("RunSpec 缺少 " + field);
        }
    }

    @SuppressWarnings("unchecked")
    private void normalizeDataset(Map<String, Object> runSpec) {
        Object value = runSpec.get("dataset");
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalStateException("RunSpec 缺少 dataset");
        }
        Map<String, Object> dataset = new LinkedHashMap<>();
        raw.forEach((key, item) -> {
            if (key instanceof String) dataset.put((String) key, item);
        });
        requireRunSpecField(dataset, "id");
        requireRunSpecField(dataset, "version");
        requireRunSpecField(dataset, "manifestHash");
        requireRunSpecField(dataset, "adjustmentMode");
        dataset.putIfAbsent("frequency", "daily");
        dataset.putIfAbsent("sourceRef", "dataset://" + dataset.get("id") + "/" + dataset.get("version"));
        runSpec.put("dataset", dataset);
    }

    @SuppressWarnings("unchecked")
    private void normalizeSnapshot(Map<String, Object> runSpec, String field, String versionField) {
        if (runSpec.get(field) instanceof Map<?, ?>) return;
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("versionId", runSpec.get(versionField));
        snapshot.put("snapshot", Map.of());
        runSpec.put(field, snapshot);
    }

    private Map<String, Object> defaultLimits() {
        return Map.of("wallSeconds", 300, "cpuSeconds", 300, "memoryBytes", 4294967296L,
                "maxOutputBytes", 1048576, "maxProcesses", 128);
    }

    private URI runUri(String runId) {
        return baseUri.resolve("v1/backtests/" + encodeRunId(runId));
    }

    private String encodeRunId(String runId) {
        if (runId == null || !runId.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Gateway runId 格式无效");
        }
        return runId;
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) throw new IllegalArgumentException("Gateway 地址不能为空");
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }

    private static String sha256(String body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Gateway payload 摘要计算失败", exception);
        }
    }
}
