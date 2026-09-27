package com.helix.quant.backtest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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

    private HttpExecutionGatewayClient client() {
        return new HttpExecutionGatewayClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                Duration.ofSeconds(2), SECRET, objectMapper);
    }

    private static OutboxEvent event(String eventId, String runId) {
        String code = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        return new OutboxEvent(eventId, "backtest_run", runId, "BACKTEST_SUBMIT_REQUESTED", Map.of(
                "strategyVersionId", "sv_1",
                "strategyCode", code,
                "strategyCodeHash", "sha256:" + sha256(code),
                "strategyEntryPoint", "qwesdk_callback_v1",
                "parameters", Map.of("shortWindow", 5),
                "dataset", Map.of("id", "cn-stock-daily", "version", "2026-08-11", "manifestHash", "sha256:dataset",
                        "adjustmentMode", "qfq", "frequency", "daily",
                        "sourceRef", "dataset://cn-stock-daily/2026-08-11")),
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
