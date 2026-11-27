package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/**
 * 基于 HTTP 的执行网关客户端（{@code helix.execution.gateway.enabled=true} 时装配）。
 *
 * <p>协议边界：{@code POST {base}/v1/backtests/{runId}} 提交 RunSpec；{@code POST {base}/v1/backtests/{runId}/cancel}
 * 请求取消。请求头含 X-Request-Id（事件 id）、X-Idempotency-Key（runId）、X-Timestamp（UTC）、
 * X-Payload-SHA256（body 的 {@code sha256:<hex>}）与 X-Helix-Internal-Signature（HMAC-SHA256，见
 * {@link InternalRequestSignatureVerifier#sign}）。非 2xx 视为失败并抛异常，交由 Outbox 重试；
 * 提交响应须为 JSON 对象且含 gatewayRequestId/celeryTaskId。
 */
@Component
@ConditionalOnProperty(
        prefix = "helix.execution.gateway",
        name = "enabled",
        havingValue = "true"
)
public class HttpExecutionGatewayClient implements ExecutionGatewayClient {
    private static final Pattern SAFE_SYMBOL = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,31}$");
    /** 执行口径白名单；缺省时不写入 RunSpec，由 Worker 沿用信号口径。 */
    private static final Set<String> EXECUTION_ADJUSTMENT_MODES = Set.of("none", "qfq", "hfq");
    private static final Set<String> DATASET_FIELDS = Set.of(
            "id", "version", "manifestHash", "adjustmentMode", "frequency", "sourceMode",
            "storageMode", "schemaVersion", "sourceType", "manifest", "componentCoverage",
            "auxiliaryComponents", "displayName");
    private static final Set<String> AUXILIARY_VIEW_FIELDS = Set.of(
            "role", "id", "version", "manifestHash", "projectionHash", "coverage",
            "qualityStatus", "pointInTime", "executionMappings");
    private static final Set<String> AUXILIARY_BASE_FIELDS = Set.of(
            "role", "id", "version", "manifestHash", "projectionHash", "coverage",
            "qualityStatus", "pointInTime", "executionMappings", "storageMode", "sourceCutoffs");
    private static final Set<String> AUXILIARY_ROLES = Set.of(
            "industryClassification", "industryConstituents", "industryIndex",
            "marketIndexDaily", "indexConstituents",
            "industryCongestion",
            // 财务指标：按报告可见日 as-of 合并，不进行情面板。
            "financialMetrics");
    private static final Pattern SAFE_CLICKHOUSE_IDENTIFIER =
            Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    private static final Pattern UNSIGNED_DECIMAL = Pattern.compile("^[0-9]+$");
    private static final Pattern SHA256_HASH = Pattern.compile("^sha256:[0-9a-f]{64}$");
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

    /**
     * 提交回测任务：POST {@code {base}/v1/backtests/{runId}}，body 为 RunSpec。
     * 以事件 eventId 作 X-Request-Id、runId 作 X-Idempotency-Key，并附带 HMAC 签名。
     * 非 2xx 或响应缺少任务关联信息时抛异常（交由 Outbox 重试）。
     */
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
                throw gatewayRejection(response, "Execution Gateway");
            }
            return parseSubmission(response.body());
        } catch (IOException exception) {
            throw new IllegalStateException("Execution Gateway request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execution Gateway request interrupted", exception);
        }
    }

    /**
     * 请求取消：POST {@code {base}/v1/backtests/{runId}/cancel}，body 为 {@code {"runId":...}}。
     * 幂等键为 {@code cancel_{runId}}。Gateway 明确返回 {@code TASK_NOT_FOUND} 表示远端已无任务，
     * 取消目标已经达成，因此按成功收敛；其他非 2xx 继续抛异常供 Outbox 重试。
     */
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
            if (response.statusCode() == 404 && isTaskNotFound(response.body())) {
                return;
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw gatewayRejection(response, "Execution Gateway cancellation");
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Execution Gateway cancellation request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execution Gateway cancellation request interrupted", exception);
        }
    }

    private boolean isTaskNotFound(String responseBody) {
        try {
            var response = objectMapper.readTree(responseBody);
            return response != null && "TASK_NOT_FOUND".equals(response.path("code").asText());
        } catch (JsonProcessingException exception) {
            return false;
        }
    }

    /**
     * 把网关的 4xx/5xx 响应变成可定位的异常。
     *
     * <p>Gateway 的 400 响应体带 {@code code/message}（例如
     * {@code DATASET_AUXILIARY_COVERAGE_INSUFFICIENT}），只报 HTTP 400 会让
     * Outbox 重试日志和运行详情完全看不出拒绝原因。这里保留错误码与消息，
     * 非 JSON 响应则回退到原始文本。</p>
     */
    private IllegalStateException gatewayRejection(HttpResponse<String> response, String action) {
        String code = "GATEWAY_HTTP_" + response.statusCode();
        String message = response.body();
        try {
            var error = objectMapper.readTree(response.body());
            if (error != null && error.path("code").isTextual()
                    && !error.path("code").asText().isBlank()) {
                code = error.path("code").asText();
            }
            if (error != null && error.path("message").isTextual()
                    && !error.path("message").asText().isBlank()) {
                message = error.path("message").asText();
            }
        } catch (JsonProcessingException ignored) {
            // 非 JSON 响应保留原始文本，至少能看到网关返回了什么。
        }
        message = message == null ? "" : message.substring(0, Math.min(message.length(), 400));
        return new IllegalStateException(action + " returned HTTP "
                + response.statusCode() + " [" + code + "]: " + message);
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
        validateOptionalSymbols(runSpec);
        normalizeDataset(runSpec);
        normalizeExecutionAdjustmentMode(runSpec);
        normalizeSnapshot(runSpec, "costModel", "costModelVersionId");
        normalizeSnapshot(runSpec, "riskRuleSet", "riskRuleSetVersionId");
        runSpec.putIfAbsent("limits", defaultLimits());
        runSpec.putIfAbsent("runtime", Map.of("qwesdkVersion", QweSdkRuntimeVersion.CURRENT));
        try {
            return objectMapper.writeValueAsString(runSpec);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Execution Gateway RunSpec 无法序列化", exception);
        }
    }

    private void validateOptionalSymbols(Map<String, Object> runSpec) {
        Object value = runSpec.get("symbols");
        if (value == null) {
            return;
        }
        if (!(value instanceof List<?> symbols)) {
            throw new IllegalStateException("RunSpec symbols 格式不合法");
        }
        for (Object symbol : symbols) {
            if (!(symbol instanceof String text) || !SAFE_SYMBOL.matcher(text.trim()).matches()) {
                throw new IllegalStateException("RunSpec symbols 格式不合法");
            }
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
            if (key instanceof String field && DATASET_FIELDS.contains(field)) {
                dataset.put(field, item);
            }
        });
        requireRunSpecField(dataset, "id");
        requireRunSpecField(dataset, "version");
        requireRunSpecField(dataset, "manifestHash");
        requireRunSpecField(dataset, "adjustmentMode");
        if (dataset.containsKey("auxiliaryComponents")) {
            dataset.put("auxiliaryComponents", normalizeAuxiliaryComponents(dataset.get("auxiliaryComponents")));
        }
        dataset.putIfAbsent("frequency", "daily");
        dataset.putIfAbsent("sourceRef", "dataset://" + dataset.get("id") + "/" + dataset.get("version"));
        runSpec.put("dataset", dataset);
    }

    private List<Map<String, Object>> normalizeAuxiliaryComponents(Object value) {
        if (!(value instanceof List<?> components)) {
            throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
        }
        return components.stream().map(raw -> {
            if (!(raw instanceof Map<?, ?> component)) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : component.entrySet()) {
                if (entry.getKey() instanceof String field
                        && (AUXILIARY_VIEW_FIELDS.contains(field) || AUXILIARY_BASE_FIELDS.contains(field))) {
                    normalized.put(field, entry.getValue());
                }
            }
            // current_view 投影没有冻结 cutoff；Jackson 序列化 record 时会把这两个
            // 可选字段写成 null。null 与字段缺失语义相同，不能据此误判为
            // versioned_base，否则所有滚动视图辅助角色都会被 Outbox 拒绝。
            boolean hasStorageMode = normalized.get("storageMode") != null;
            boolean hasSourceCutoffs = normalized.get("sourceCutoffs") != null;
            if (hasStorageMode != hasSourceCutoffs) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            boolean versionedBase = hasStorageMode;
            if (!versionedBase) {
                normalized.remove("storageMode");
                normalized.remove("sourceCutoffs");
            }
            Set<String> requiredFields = versionedBase ? AUXILIARY_BASE_FIELDS : AUXILIARY_VIEW_FIELDS;
            if (normalized.size() != requiredFields.size()
                    || !(normalized.get("coverage") instanceof Map<?, ?> coverage)
                    || !(normalized.get("pointInTime") instanceof Boolean)) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            for (String field : List.of("role", "id", "version", "manifestHash", "projectionHash", "qualityStatus")) {
                if (!(normalized.get(field) instanceof String text) || text.isBlank()) {
                    throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
                }
            }
            if (!AUXILIARY_ROLES.contains(String.valueOf(normalized.get("role")))
                    || !SHA256_HASH.matcher(String.valueOf(normalized.get("manifestHash"))).matches()
                    || !SHA256_HASH.matcher(String.valueOf(normalized.get("projectionHash"))).matches()) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            Map<String, Object> safeCoverage = new LinkedHashMap<>();
            for (String field : List.of("start", "end")) {
                if (!(coverage.get(field) instanceof String text) || text.isBlank()) {
                    throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
                }
                safeCoverage.put(field, text);
            }
            normalized.put("coverage", Map.copyOf(safeCoverage));
            if (!(normalized.get("executionMappings") instanceof Map<?, ?> executionMappings)
                    || executionMappings.size() != 1
                    || !executionMappings.containsKey(normalized.get("role"))) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            Object table = executionMappings.get(normalized.get("role"));
            if (!(table instanceof String tableName)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(tableName).matches()) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            normalized.put("executionMappings", Map.of(String.valueOf(normalized.get("role")), tableName));
            if (versionedBase) {
                normalizeAuxiliaryBaseProjection(normalized, tableName);
            }
            if (!ManifestHashing.sha256Excluding(normalized, "projectionHash", objectMapper)
                    .equals(normalized.get("projectionHash"))) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents projectionHash 不匹配");
            }
            return Map.copyOf(normalized);
        }).toList();
    }

    private void normalizeAuxiliaryBaseProjection(Map<String, Object> normalized, String mappingTable) {
        if (!"versioned_base".equals(normalized.get("storageMode"))
                || !(normalized.get("sourceCutoffs") instanceof Map<?, ?> sourceCutoffs)
                || sourceCutoffs.isEmpty()) {
            throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
        }
        Map<String, Object> safeCutoffs = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : sourceCutoffs.entrySet()) {
            if (!(entry.getKey() instanceof String tableName)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(tableName).matches()
                    || !(entry.getValue() instanceof String cutoff)
                    || !UNSIGNED_DECIMAL.matcher(cutoff).matches()) {
                throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
            }
            safeCutoffs.put(tableName, cutoff);
        }
        if (!safeCutoffs.containsKey(mappingTable) || mappingTable.startsWith("qv_")) {
            throw new IllegalStateException("RunSpec dataset.auxiliaryComponents 格式不合法");
        }
        normalized.put("sourceCutoffs", Map.copyOf(safeCutoffs));
    }

    /**
     * 校验执行口径白名单。缺省时不写入，让 Worker 沿用信号口径；显式给出时必须合法，
     * 否则执行消息会在 Worker 边界被拒，错误定位更远。
     */
    private void normalizeExecutionAdjustmentMode(Map<String, Object> runSpec) {
        Object value = runSpec.get("executionAdjustmentMode");
        if (value == null) {
            return;
        }
        if (!(value instanceof String text) || !EXECUTION_ADJUSTMENT_MODES.contains(text.trim())) {
            throw new IllegalStateException("RunSpec executionAdjustmentMode 不受支持");
        }
        runSpec.put("executionAdjustmentMode", text.trim());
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
                "maxOutputBytes", 16 * 1024 * 1024, "maxProcesses", 128);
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
