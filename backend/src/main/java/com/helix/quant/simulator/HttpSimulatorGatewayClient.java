package com.helix.quant.simulator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.backtest.ExecutionGatewaySubmission;
import com.helix.quant.backtest.InternalRequestSignatureVerifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

@Component
@ConditionalOnProperty(
        prefix = "helix.execution.gateway",
        name = "enabled",
        havingValue = "true"
)
public class HttpSimulatorGatewayClient implements SimulatorGatewayClient {
    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final String signingSecret;
    private final ObjectMapper objectMapper;

    @Autowired
    public HttpSimulatorGatewayClient(
            @Value("${helix.execution.gateway.base-url}") String baseUrl,
            @Value("${helix.execution.gateway.request-timeout-ms:5000}") long requestTimeoutMs,
            @Value("${helix.execution.gateway.signing-secret:${helix.execution.internal-signing-secret}}") String signingSecret,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)),
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(requestTimeoutMs)).build(),
                Duration.ofMillis(requestTimeoutMs), signingSecret, objectMapper);
    }

    public HttpSimulatorGatewayClient(URI baseUri, HttpClient client, Duration requestTimeout,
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
    public ExecutionGatewaySubmission submitSimDay(String advanceId, Map<String, Object> simDaySpec,
                                                   String idempotencyKey) {
        String body;
        try {
            body = objectMapper.writeValueAsString(simDaySpec);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("SimDaySpec 无法序列化", exception);
        }
        HttpRequest request = HttpRequest.newBuilder(advanceUri(advanceId))
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Request-Id", advanceId)
                .header("X-Idempotency-Key", idempotencyKey)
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

    private ExecutionGatewaySubmission parseSubmission(String responseBody) {
        try {
            var response = objectMapper.readTree(responseBody);
            return new ExecutionGatewaySubmission(
                    response.path("gatewayRequestId").asText(null),
                    response.path("celeryTaskId").asText(null),
                    response.path("queueName").asText(null));
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IllegalStateException("Execution Gateway 响应缺少有效任务关联信息", exception);
        }
    }

    private URI advanceUri(String advanceId) {
        if (advanceId == null || !advanceId.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Gateway advanceId 格式无效");
        }
        return baseUri.resolve("v1/simulator/advances/" + advanceId);
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) throw new IllegalArgumentException("Gateway 地址不能为空");
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }

    private static String sha256(String body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Gateway payload 摘要计算失败", exception);
        }
    }
}
