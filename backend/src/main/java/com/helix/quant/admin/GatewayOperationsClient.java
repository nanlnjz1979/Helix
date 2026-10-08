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

/**
 * 执行网关（execution-gateway）运维状态查询客户端。
 *
 * <p>通过内部签名请求 {@code GET /internal/v1/ops/summary} 获取队列/运行/失败任务数。
 * 采用"永不抛出"的降级策略：未启用→DISABLED，未配置地址→DOWN，网络或解析异常→DOWN/UNKNOWN，
 * 由上层（{@link AdminOverviewService}）决定如何展示。
 *
 * <p>请求签名口径（须与网关校验端一致）：待签串为 {@code timestamp + "\nGET\n" + path}，
 * 由 {@link InternalRequestSignatureVerifier#sign} 生成并放入 {@code X-Helix-Internal-Signature}，
 * 时间戳（UTC ISO-8601）放入 {@code X-Timestamp}。
 */
@Component
public class GatewayOperationsClient {
    /** 网关运维摘要接口路径。 */
    private static final String SUMMARY_PATH = "/internal/v1/ops/summary";

    /** 是否启用网关运维查询；关闭时直接返回 DISABLED。 */
    private final boolean enabled;
    /** 网关基址（已补尾斜杠）；未配置时为 null。 */
    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    /** 内部请求签名密钥；启用时不可为空。 */
    private final String signingSecret;
    private final ObjectMapper objectMapper;
    /** 用于生成请求时间戳，可注入以便测试。 */
    private final Clock clock;

    /**
     * 生产构造：从配置读取开关/地址/超时/签名密钥，并据此构建 HttpClient。
     * 地址为空则视为未配置（baseUri=null）；超时同时用于连接与请求。
     */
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

    /** 测试/内部构造：校验不变式——启用时基址与签名密钥均不可为空。 */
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

    /**
     * 查询网关运维摘要；任何失败都降级为 DISABLED/DOWN/UNKNOWN，绝不抛出。
     * 被中断时恢复线程中断标志后再返回。
     */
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

    /**
     * 解析响应体：仅当 service=execution-gateway、status=UP、queueName=backtest 且三个计数字段为非负整数时，
     * 返回 UP；否则返回 UNKNOWN（避免把格式不符的响应误判为健康）。
     */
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

    /** 读取并校验非负整数字段；缺失、非整数或为负则抛 IllegalArgumentException 交由上层降级。 */
    private long nonNegativeInteger(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isIntegralNumber() || value.asLong() < 0) {
            throw new IllegalArgumentException("Gateway 字段无效：" + field);
        }
        return value.asLong();
    }

    /** 规整基址：确保以 "/" 结尾，便于用 resolve 拼接相对路径。 */
    private static String normalizeBaseUrl(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }
}
