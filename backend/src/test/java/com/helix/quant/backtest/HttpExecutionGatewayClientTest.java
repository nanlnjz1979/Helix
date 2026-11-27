package com.helix.quant.backtest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpExecutionGatewayClientTest {
    private static final String SECRET = "gateway-test-secret";
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private HttpServer server;
    private AtomicReference<HttpExchange> exchangeRef;
    private AtomicReference<String> bodyRef;

    @BeforeEach
    void setUp() throws IOException {
        exchangeRef = new AtomicReference<>();
        bodyRef = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/backtests", exchange -> {
            exchangeRef.set(exchange);
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodyRef.set(body);
            respond(exchange, 202, "{\"accepted\":true,\"gatewayRequestId\":\"gw_3\",\"celeryTaskId\":\"celery_3\",\"queueName\":\"backtest\"}");
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void postsRunSpecWithRequestIdentitySignatureAndPayloadDigest() throws Exception {
        HttpExecutionGatewayClient client = client();
        OutboxEvent event = event("obx_1", "bt_1");

        client.publish(event);

        HttpExchange exchange = exchangeRef.get();
        String body = bodyRef.get();
        Map<String, Object> request = objectMapper.readValue(body, new TypeReference<>() { });
        assertThat(exchange.getRequestURI().getPath()).isEqualTo("/v1/backtests/bt_1");
        assertThat(request).containsEntry("runId", "bt_1");
        assertThat(request).containsEntry("requestId", "obx_1");
        assertThat(request).containsEntry("schemaVersion", "1.0");
        assertThat(((Map<?, ?>) request.get("runtime")).get("qwesdkVersion")).isEqualTo(QweSdkRuntimeVersion.CURRENT);
        assertThat(request).containsEntry("symbols", List.of("000001.SZ"));
        assertThat(((Map<?, ?>) request.get("limits")).get("maxOutputBytes"))
                .isEqualTo(16 * 1024 * 1024);
        assertThat(exchange.getRequestHeaders().getFirst("X-Request-Id")).isEqualTo("obx_1");
        assertThat(exchange.getRequestHeaders().getFirst("X-Idempotency-Key")).isEqualTo("bt_1");
        assertThat(exchange.getRequestHeaders().getFirst("X-Helix-Internal-Signature"))
                .isEqualTo(InternalRequestSignatureVerifier.sign(SECRET, body));
        assertThat(exchange.getRequestHeaders().getFirst("X-Payload-SHA256"))
                .isEqualTo("sha256:" + sha256(body));
        assertThat(exchange.getRequestHeaders().getFirst("X-Timestamp")).isNotBlank();
    }

    @Test
    void returnsGatewaySubmissionMetadataFromAcceptedResponse() {
        ExecutionGatewaySubmission submission = client().publish(event("obx_3", "bt_3"));

        assertThat(submission.gatewayRequestId()).isEqualTo("gw_3");
        assertThat(submission.celeryTaskId()).isEqualTo("celery_3");
        assertThat(submission.queueName()).isEqualTo("backtest");
    }

    @Test
    void postsAuthenticatedCancellationToTheGatewayControlRoute() {
        client().cancel("bt_5");

        HttpExchange exchange = exchangeRef.get();
        assertThat(exchange.getRequestURI().getPath()).isEqualTo("/v1/backtests/bt_5/cancel");
        assertThat(exchange.getRequestHeaders().getFirst("X-Helix-Internal-Signature")).isNotBlank();
        assertThat(exchange.getRequestHeaders().getFirst("X-Payload-SHA256")).isEqualTo("sha256:" + sha256(bodyRef.get()));
    }

    @Test
    void treatsTaskNotFoundAsAnIdempotentCancellation() {
        server.removeContext("/v1/backtests");
        server.createContext("/v1/backtests", exchange -> {
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 404, "{\"code\":\"TASK_NOT_FOUND\"}");
        });

        client().cancel("bt_already_finished");
    }

    @Test
    void stillFailsForA404ThatIsNotTaskNotFound() {
        server.removeContext("/v1/backtests");
        server.createContext("/v1/backtests", exchange -> {
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 404, "{\"code\":\"NOT_FOUND\"}");
        });

        assertThatThrownBy(() -> client().cancel("bt_5"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 404");
    }

    @Test
    void surfacesGatewayErrorCodeAndMessageFromRejectedSubmission() {
        server.removeContext("/v1/backtests");
        server.createContext("/v1/backtests", exchange -> {
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 400, "{\"code\":\"DATASET_AUXILIARY_COVERAGE_INSUFFICIENT\","
                    + "\"message\":\"auxiliary dataset financialMetrics does not cover the requested date range\"}");
        });

        assertThatThrownBy(() -> client().publish(event("obx_400", "bt_400")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 400")
                .hasMessageContaining("DATASET_AUXILIARY_COVERAGE_INSUFFICIENT")
                .hasMessageContaining("does not cover the requested date range");
    }

    @Test
    void allowsMissingOrEmptySymbolsAndRejectsMalformedProvidedSymbols() throws Exception {
        client().publish(event("obx_missing", "bt_missing", null, false));
        Map<String, Object> missingSymbols = objectMapper.readValue(bodyRef.get(), new TypeReference<>() { });
        assertThat(missingSymbols).doesNotContainKey("symbols");

        exchangeRef.set(null);
        bodyRef.set(null);
        client().publish(event("obx_empty", "bt_empty", List.of(), true));
        Map<String, Object> emptySymbols = objectMapper.readValue(bodyRef.get(), new TypeReference<>() { });
        assertThat(emptySymbols).containsEntry("symbols", List.of());

        exchangeRef.set(null);
        bodyRef.set(null);
        assertThatThrownBy(() -> client().publish(event("obx_blank", "bt_blank", List.of(" "), true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("symbols");
        assertThatThrownBy(() -> client().publish(event("obx_type", "bt_type", List.of(1), true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("symbols");
        assertThat(exchangeRef.get()).isNull();
        assertThat(bodyRef.get()).isNull();
    }

    @Test
    void failsClosedWhenGatewayReturnsNonSuccess() throws IOException {
        server.removeContext("/v1/backtests");
        server.createContext("/v1/backtests", exchange -> respond(exchange, 503, "gateway unavailable"));

        assertThatThrownBy(() -> client().publish(event("obx_2", "bt_2")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("503");
    }

    @Test
    void failsClosedWhenAcceptedResponseOmitsTaskCorrelation() throws IOException {
        server.removeContext("/v1/backtests");
        server.createContext("/v1/backtests", exchange -> respond(exchange, 202, "{\"accepted\":true}"));

        assertThatThrownBy(() -> client().publish(event("obx_4", "bt_4")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺少有效任务关联信息");
    }

    @Test
    void forwardsExecutionAdjustmentModeInRunSpec() throws Exception {
        client().publish(dualModeEvent("none"));

        Map<String, Object> request = objectMapper.readValue(bodyRef.get(), new TypeReference<>() { });
        assertThat(request).containsEntry("executionAdjustmentMode", "none");
        assertThat(request).containsEntry("strategyEntryPoint", "qwesdk_script");
    }

    @Test
    void rejectsUnsupportedExecutionAdjustmentModeBeforeDispatch() {
        assertThatThrownBy(() -> client().publish(dualModeEvent("raw")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("executionAdjustmentMode");
        assertThat(bodyRef.get()).isNull();
    }

    @Test
    void forwardsVersionedBaseAuxiliaryProjectionWithCutoffs() throws Exception {
        Map<String, Object> component = auxiliaryComponent("versioned_base");
        client().publish(eventWithAuxiliary(component));

        Map<String, Object> request = objectMapper.readValue(bodyRef.get(), new TypeReference<>() { });
        Map<String, Object> dataset = (Map<String, Object>) request.get("dataset");
        Map<String, Object> forwarded = (Map<String, Object>)
                ((List<?>) dataset.get("auxiliaryComponents")).getFirst();
        assertThat(forwarded).containsEntry("storageMode", "versioned_base");
        assertThat(forwarded.get("sourceCutoffs"))
                .isEqualTo(Map.of("index_daily", "404", "stock_index_v", "405"));
    }

    @Test
    void forwardsCurrentViewAuxiliaryProjectionWithExplicitNullOptionalFields() throws Exception {
        Map<String, Object> component = currentViewAuxiliaryComponent();
        client().publish(eventWithAuxiliary(component));

        Map<String, Object> request = objectMapper.readValue(bodyRef.get(), new TypeReference<>() { });
        Map<String, Object> dataset = (Map<String, Object>) request.get("dataset");
        Map<String, Object> forwarded = (Map<String, Object>)
                ((List<?>) dataset.get("auxiliaryComponents")).getFirst();
        assertThat(forwarded).containsExactlyInAnyOrderEntriesOf(component.entrySet().stream()
                .filter(entry -> entry.getValue() != null)
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        assertThat(forwarded).doesNotContainKeys("storageMode", "sourceCutoffs");
    }

    @Test
    void rejectsVersionedBaseAuxiliaryProjectionWhenCutoffsAreTamperedWith() {
        Map<String, Object> component = auxiliaryComponent("versioned_base");
        component.put("sourceCutoffs", Map.of("index_daily", "999", "stock_index_v", "405"));

        assertThatThrownBy(() -> client().publish(eventWithAuxiliary(component)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("projectionHash 不匹配");
        assertThat(bodyRef.get()).isNull();
    }

    private static OutboxEvent dualModeEvent(String executionAdjustmentMode) {
        String code = "def main(runtime):\n    return runtime\n";
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("strategyCode", code);
        payload.put("strategyCodeHash", "sha256:" + sha256(code));
        payload.put("strategyEntryPoint", "qwesdk_script");
        payload.put("dataset", Map.of("id", "cn-stock-daily", "version", "2026-08-11",
                "manifestHash", "sha256:dataset", "adjustmentMode", "hfq"));
        payload.put("executionAdjustmentMode", executionAdjustmentMode);
        return new OutboxEvent("obx_dual", "backtest_run", "bt_dual", "BACKTEST_SUBMIT_REQUESTED", payload,
                OffsetDateTime.of(2026, 8, 15, 5, 0, 0, 0, ZoneOffset.UTC));
    }

    private static OutboxEvent eventWithAuxiliary(Map<String, Object> component) {
        Map<String, Object> payload = new LinkedHashMap<>();
        String code = "def main(runtime):\n    return runtime\n";
        payload.put("strategyCode", code);
        payload.put("strategyCodeHash", "sha256:" + sha256(code));
        payload.put("strategyEntryPoint", "qwesdk_script");
        payload.put("dataset", Map.of(
                "id", "cn-stock-daily",
                "version", "2026-11-03",
                "manifestHash", "sha256:" + "a".repeat(64),
                "adjustmentMode", "hfq",
                "auxiliaryComponents", List.of(component)));
        return new OutboxEvent("obx_aux", "backtest_run", "bt_aux", "BACKTEST_SUBMIT_REQUESTED", payload,
                OffsetDateTime.of(2026, 11, 3, 3, 0, 0, 0, ZoneOffset.UTC));
    }

    private static Map<String, Object> auxiliaryComponent(String storageMode) {
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("role", "marketIndexDaily");
        component.put("id", "cn-index-daily");
        component.put("version", "2026-11-03");
        component.put("manifestHash", "sha256:" + "b".repeat(64));
        component.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        component.put("qualityStatus", "ready");
        component.put("pointInTime", false);
        component.put("executionMappings", Map.of("marketIndexDaily", "index_daily"));
        component.put("storageMode", storageMode);
        component.put("sourceCutoffs", Map.of("index_daily", "404", "stock_index_v", "405"));
        component.put("projectionHash", ManifestHashing.sha256Excluding(
                component, "projectionHash", new ObjectMapper()));
        return component;
    }

    private static Map<String, Object> currentViewAuxiliaryComponent() {
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("role", "marketIndexDaily");
        component.put("id", "cn-index-daily");
        component.put("version", "2026-11-04-v2");
        component.put("manifestHash", "sha256:" + "c".repeat(64));
        component.put("coverage", Map.of("start", "2010-01-01", "end", "2026-11-04"));
        component.put("qualityStatus", "ready");
        component.put("pointInTime", false);
        component.put("executionMappings", Map.of("marketIndexDaily", "index_daily"));
        component.put("storageMode", null);
        component.put("sourceCutoffs", null);
        Map<String, Object> projection = new LinkedHashMap<>();
        component.forEach((key, value) -> {
            if (value != null) projection.put(key, value);
        });
        component.put("projectionHash", ManifestHashing.sha256Excluding(
                projection, "projectionHash", new ObjectMapper()));
        return component;
    }

    private HttpExecutionGatewayClient client() {
        return new HttpExecutionGatewayClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                Duration.ofSeconds(2), SECRET, objectMapper);
    }

    private static OutboxEvent event(String eventId, String runId) {
        return event(eventId, runId, List.of("000001.SZ"), true);
    }

    private static OutboxEvent event(String eventId, String runId, Object symbols, boolean includeSymbols) {
        String code = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("strategyVersionId", "sv_1");
        payload.put("strategyCode", code);
        payload.put("strategyCodeHash", "sha256:" + sha256(code));
        payload.put("strategyEntryPoint", "qwesdk_callback_v1");
        payload.put("parameters", Map.of("shortWindow", 5));
        if (includeSymbols) {
            payload.put("symbols", symbols);
        }
        payload.put("dataset", Map.of("id", "cn-stock-daily", "version", "2026-08-11", "manifestHash", "sha256:dataset",
                "adjustmentMode", "qfq", "frequency", "daily",
                "sourceRef", "dataset://cn-stock-daily/2026-08-11"));
        return new OutboxEvent(eventId, "backtest_run", runId, "BACKTEST_SUBMIT_REQUESTED", payload,
                OffsetDateTime.of(2026, 8, 15, 5, 0, 0, 0, ZoneOffset.UTC));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static String sha256(String body) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
