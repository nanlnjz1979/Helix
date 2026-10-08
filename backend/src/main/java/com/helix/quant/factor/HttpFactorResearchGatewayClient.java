package com.helix.quant.factor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.helix.quant.system.Ids;

/**
 * 因子研究执行网关的 HTTP 客户端：把 RunSpec 提交给 QWeSDK 的 Factor Execution Gateway，并支持取消。
 *
 * <p>仅在 {@code helix.execution.gateway.enabled=true} 时装配（见 {@link ConditionalOnProperty}）。
 * 每个请求都携带 {@code X-Request-Id}/{@code X-Idempotency-Key}（网关侧去重）、{@code X-Timestamp}、
 * {@code X-Payload-SHA256}（body 摘要）与 {@code X-Helix-Internal-Signature}（HMAC 签名）。</p>
 */
@Component
@ConditionalOnProperty(prefix = "helix.execution.gateway", name = "enabled", havingValue = "true")
public class HttpFactorResearchGatewayClient implements FactorResearchGatewayClient {
    private final URI baseUri;
    private final HttpClient client;
    private final Duration timeout;
    private final String secret;
    private final ObjectMapper mapper;

    @Autowired
    public HttpFactorResearchGatewayClient(
            @Value("${helix.execution.gateway.base-url}") String baseUrl,
            @Value("${helix.execution.gateway.request-timeout-ms:5000}") long timeoutMs,
            @Value("${helix.execution.gateway.signing-secret:${helix.execution.internal-signing-secret}}") String secret,
            ObjectMapper mapper) {
        this(URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/"), HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs)).build(), Duration.ofMillis(timeoutMs), secret, mapper);
    }

    HttpFactorResearchGatewayClient(URI baseUri, HttpClient client, Duration timeout, String secret, ObjectMapper mapper) {
        this.baseUri = baseUri;
        this.client = client;
        this.timeout = timeout;
        this.secret = secret;
        this.mapper = mapper;
    }

    @Override
    public FactorGatewaySubmission submit(String runId, Map<String, Object> spec) {
        // 回填 runId；requestId 仅在 spec 未带时补一个，保证重试幂等语义一致。
        var bodyMap = new java.util.LinkedHashMap<>(spec);
        bodyMap.put("runId", runId);
        bodyMap.putIfAbsent("requestId", Ids.generate("factor_"));
        return send("v1/factor-research/" + encode(runId), serialize(bodyMap), runId, false);
    }

    @Override
    public void cancel(String runId) {
        // 取消以 "cancel_" + runId 作为幂等键，避免与提交请求共用键互相覆盖。
        var body = serialize(Map.of("runId", runId));
        send("v1/factor-research/" + encode(runId) + "/cancel", body, "cancel_" + runId, true);
    }

    // 组装并发送签名请求；非 2xx 抛 FactorGatewaySubmissionException；cancellation=true 时不解析响应体。
    private FactorGatewaySubmission send(String path, String body, String idempotencyKey, boolean cancellation) {
        String timestamp = OffsetDateTime.now(ZoneOffset.UTC).toString();
        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve(path)).timeout(timeout)
                .header("Content-Type", "application/json")
                .header("X-Request-Id", idempotencyKey)
                .header("X-Idempotency-Key", idempotencyKey)
                .header("X-Timestamp", timestamp)
                .header("X-Payload-SHA256", "sha256:" + sha256(body))
                .header("X-Helix-Internal-Signature", InternalRequestSignatureVerifier.sign(secret, body))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw gatewayRejection(response);
            }
            if (cancellation) return null;
            var result = mapper.readTree(response.body());
            return new FactorGatewaySubmission(result.path("gatewayRequestId").asText(null),
                    result.path("celeryTaskId").asText(null), result.path("queueName").asText(null));
        } catch (IOException exception) {
            throw new IllegalStateException("Factor Execution Gateway request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Factor Execution Gateway request interrupted", exception);
        }
    }

    // 把网关的拒绝响应翻译成异常：优先取响应体中的 code/message，否则回退到 HTTP 状态码。
    private FactorGatewaySubmissionException gatewayRejection(HttpResponse<String> response) {
        String code = "GATEWAY_HTTP_" + response.statusCode();
        String message = response.body();
        try {
            var error = mapper.readTree(response.body());
            if (error.path("code").isTextual() && !error.path("code").asText().isBlank()) {
                code = error.path("code").asText();
            }
            if (error.path("message").isTextual() && !error.path("message").asText().isBlank()) {
                message = error.path("message").asText();
            }
        } catch (JsonProcessingException ignored) {
            // 非 JSON 响应仍保留 HTTP 状态，避免隐藏网关故障。
        }
        message = message == null ? "" : message.substring(0, Math.min(message.length(), 400));
        return new FactorGatewaySubmissionException(code,
                "Factor Execution Gateway returned HTTP " + response.statusCode() + " [" + code + "]: " + message);
    }

    private String serialize(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Factor RunSpec cannot be serialized", exception); }
    }

    // URL 编码并把空格统一成 %20（默认的 + 在路径中语义不同）。
    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception exception) { throw new IllegalStateException("Factor request digest failed", exception); }
    }
}
