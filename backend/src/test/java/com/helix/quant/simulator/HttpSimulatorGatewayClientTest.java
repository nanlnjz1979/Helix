package com.helix.quant.simulator;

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
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class HttpSimulatorGatewayClientTest {
    private HttpServer server;
    private AtomicReference<GatewayResponse> response;

    @BeforeEach
    void setUp() throws IOException {
        response = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/simulator/advances", exchange -> {
            exchange.getRequestBody().readAllBytes();
            GatewayResponse configured = response.get();
            respond(exchange, configured.status(), configured.body());
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void preservesGatewayErrorCodeAndSafeMessageFromJsonResponse() {
        response.set(new GatewayResponse(401,
                "{\"code\":\"INVALID_SIGNATURE\",\"message\":\"signature mismatch\"}"));

        assertThat(catchThrowable(this::submit))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Execution Gateway returned HTTP 401")
                .hasMessageContaining("[INVALID_SIGNATURE]: signature mismatch");
    }

    @Test
    void preservesPlainTextGatewayError() {
        response.set(new GatewayResponse(503, "upstream worker unavailable"));

        assertThat(catchThrowable(this::submit))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Execution Gateway returned HTTP 503")
                .hasMessageContaining("upstream worker unavailable");
    }

    @Test
    void limitsOversizedGatewayMessageToFourHundredCharacters() {
        response.set(new GatewayResponse(500,
                "{\"code\":\"GATEWAY_INTERNAL_ERROR\",\"message\":\"" + "x".repeat(800) + "\"}"));

        Throwable error = catchThrowable(this::submit);

        assertThat(error).isInstanceOf(IllegalStateException.class);
        assertThat(error.getMessage())
                .contains("[GATEWAY_INTERNAL_ERROR]")
                .endsWith("x".repeat(400))
                .doesNotContain("x".repeat(401));
    }

    private void submit() {
        new HttpSimulatorGatewayClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                Duration.ofSeconds(2), "test-secret", new ObjectMapper())
                .submitSimDay("simadv_1", Map.of("schemaVersion", "1.0"), "idem_1");
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private record GatewayResponse(int status, String body) {
    }
}
