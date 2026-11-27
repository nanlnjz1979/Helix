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

/**
 * 基于 JDK HttpClient 的 {@link SimulatorGatewayClient} 实现，仅在
 * {@code helix.execution.gateway.enabled=true} 时装配。
 *
 * <p>请求头携带内部签名（{@code X-Helix-Internal-Signature}）、UTC 时间戳、payload SHA-256 与
 * 幂等键，供 Gateway 校验来源、完整性与去重；HTTP 非 2xx 或 IO 异常统一转为
 * {@link IllegalStateException}，由上层标记推进失败。</p>
 */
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

    /**
     * 组装并同步提交单日执行请求。
     *
     * <p>非 2xx 响应、序列化失败、IO/中断均转为 {@link IllegalStateException}（中断时恢复中断标志）。</p>
     */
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
                throw gatewayRejection(response);
            }
            return parseSubmission(response.body());
        } catch (IOException exception) {
            throw new IllegalStateException("Execution Gateway request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execution Gateway request interrupted", exception);
        }
    }

    // 保留网关返回的安全错误码与消息，便于上层定位签名、队列或 Worker 故障。
    private IllegalStateException gatewayRejection(HttpResponse<String> response) {
        String code = "GATEWAY_HTTP_" + response.statusCode();
        String message = response.body();
        try {
            var error = objectMapper.readTree(response.body());
            if (error.path("code").isTextual() && !error.path("code").asText().isBlank()) {
                code = error.path("code").asText();
            }
            if (error.path("message").isTextual() && !error.path("message").asText().isBlank()) {
                message = error.path("message").asText();
            }
        } catch (JsonProcessingException ignored) {
            // 非 JSON 响应回退为 HTTP 状态与原始文本。
        }
        message = message == null ? "" : message.substring(0, Math.min(message.length(), 400));
        return new IllegalStateException("Execution Gateway returned HTTP "
                + response.statusCode() + " [" + code + "]: " + message);
    }

    /** 从响应体解析出任务关联信息；缺失有效字段时抛 {@link IllegalStateException}。 */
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

    // 校验 advanceId 仅含安全字符，避免路径注入后拼接到 baseUri
    private URI advanceUri(String advanceId) {
        if (advanceId == null || !advanceId.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Gateway advanceId 格式无效");
        }
        return baseUri.resolve("v1/simulator/advances/" + advanceId);
    }

    // 统一补齐结尾斜杠，保证 resolve 相对路径时不会丢掉 baseUrl 的最后一段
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
