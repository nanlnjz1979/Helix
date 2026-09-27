package com.helix.quant.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.backtest.InternalRequestSignatureVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

@Component
public class GatewayOperationsClient {
    private static final String SUMMARY_PATH = "/internal/v1/ops/summary";

    private final boolean enabled;
    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final String signingSecret;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public GatewayOperationsClient(
            @Value("${helix.execution.gateway.enabled:false}") boolean enabled,
            @Value("${helix.execution.gateway.base-url:}") String baseUrl,
            @Value("${helix.execution.gateway.ops-timeout-ms:1000}") long requestTimeoutMs,
            @Value("${helix.execution.gateway.signing-secret:${helix.execution.internal-signing-secret}}") String signingSecret,
            ObjectMapper objectMapper) {
        this(enabled,
                baseUrl == null || baseUrl.isBlank() ? null : URI.create(normalizeBaseUrl(baseUrl)),
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(requestTimeoutMs)).build(),
                Duration.ofMillis(requestTimeoutMs), signingSecret, objectMapper, Clock.systemUTC());
    }

    GatewayOperationsClient(boolean enabled, URI baseUri, HttpClient client, Duration requestTimeout,
                            String signingSecret, ObjectMapper objectMapper, Clock clock) {
        this.enabled = enabled;
        this.baseUri = baseUri;
        this.client = Objects.requireNonNull(client, "client");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.signingSecret = signingSecret;
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (enabled && (baseUri == null || signingSecret == null || signingSecret.isBlank())) {
            throw new IllegalArgumentException("Gateway 运维地址和签名密钥不能为空");
        }
    }

    public GatewayOperationsSummary fetch() {
        if (!enabled) return GatewayOperationsSummary.disabled();
        if (baseUri == null) return GatewayOperationsSummary.down("Gateway 地址未配置");

        String timestamp = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).toString();
        String signature = InternalRequestSignatureVerifier.sign(
                signingSecret, timestamp + "\nGET\n" + SUMMARY_PATH);
        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve(SUMMARY_PATH.substring(1)))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header("X-Timestamp", timestamp)
                .header("X-Helix-Internal-Signature", signature)
                .GET()
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return GatewayOperationsSummary.down("Gateway 返回 HTTP " + response.statusCode());
            }
            return parse(response.body());
        } catch (IOException exception) {
            return GatewayOperationsSummary.down("Gateway 连接失败");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return GatewayOperationsSummary.down("Gateway 请求被中断");
        }
    }

    private GatewayOperationsSummary parse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject()
                    || !"execution-gateway".equals(root.path("service").asText())
                    || !"UP".equals(root.path("status").asText())
                    || !"backtest".equals(root.path("queueName").asText())) {
                return GatewayOperationsSummary.unknown("Gateway 响应格式无效");
            }
            long queued = nonNegativeInteger(root, "queuedTasks");
            long running = nonNegativeInteger(root, "runningTasks");
            long failed = nonNegativeInteger(root, "failedTasksLast24h");
            return GatewayOperationsSummary.up(queued, running, failed);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            return GatewayOperationsSummary.unknown("Gateway 响应格式无效");
        }
    }

    private long nonNegativeInteger(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isIntegralNumber() || value.asLong() < 0) {
            throw new IllegalArgumentException("Gateway 字段无效：" + field);
        }
        return value.asLong();
    }

    private static String normalizeBaseUrl(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }
}
