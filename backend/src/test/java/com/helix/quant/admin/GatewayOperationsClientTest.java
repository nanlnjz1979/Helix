package com.helix.quant.admin;

import com.helix.quant.backtest.InternalRequestSignatureVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayOperationsClientTest {
    // 仅用于本地 HMAC 断言，避免把看似真实的长密钥写入测试源码。
    private static final String SECRET = "gateway-ops-test";
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void fetchesSummaryWithMethodAndPathSignature() throws Exception {
        AtomicReference<String> timestamp = new AtomicReference<>();
        AtomicReference<String> signature = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/ops/summary", exchange -> {
            timestamp.set(exchange.getRequestHeaders().getFirst("X-Timestamp"));
            signature.set(exchange.getRequestHeaders().getFirst("X-Helix-Internal-Signature"));
            byte[] body = "{\"service\":\"execution-gateway\",\"status\":\"UP\",\"checkedAt\":\"2026-08-30T10:00:00Z\",\"queueName\":\"backtest\",\"queuedTasks\":2,\"runningTasks\":1,\"failedTasksLast24h\":4}".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        GatewayOperationsSummary result = client(true).fetch();

        assertThat(result.status()).isEqualTo("UP");
        assertThat(result.queuedTasks()).isEqualTo(2L);
        assertThat(result.runningTasks()).isEqualTo(1L);
        assertThat(result.failedTasksLast24h()).isEqualTo(4L);
        assertThat(signature.get()).isEqualTo(InternalRequestSignatureVerifier.sign(
                SECRET, timestamp.get() + "\nGET\n/internal/v1/ops/summary"));
    }

    @Test
    void reportsDisabledWithoutCallingGateway() {
        GatewayOperationsClient client = new GatewayOperationsClient(
                false, URI.create("http://127.0.0.1:1/"), HttpClient.newHttpClient(),
                Duration.ofMillis(100), SECRET, new ObjectMapper(), fixedClock());

        assertThat(client.fetch()).isEqualTo(GatewayOperationsSummary.disabled());
    }

    @Test
    void reportsDownWhenGatewayCannotBeReached() {
        GatewayOperationsClient client = new GatewayOperationsClient(
                true, URI.create("http://127.0.0.1:1/"), HttpClient.newHttpClient(),
                Duration.ofMillis(100), SECRET, new ObjectMapper(), fixedClock());

        assertThat(client.fetch()).isEqualTo(GatewayOperationsSummary.down("Gateway 连接失败"));
    }

    @Test
    void reportsUnknownWhenGatewayReturnsInvalidJson() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/ops/summary", exchange -> {
            byte[] body = "not-json".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        assertThat(client(true).fetch()).isEqualTo(GatewayOperationsSummary.unknown("Gateway 响应格式无效"));
    }

    private GatewayOperationsClient client(boolean enabled) {
        return new GatewayOperationsClient(
                enabled,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"),
                HttpClient.newHttpClient(), Duration.ofSeconds(2), SECRET,
                new ObjectMapper(), fixedClock());
    }

    private Clock fixedClock() {
        return Clock.fixed(Instant.parse("2026-08-30T10:00:00Z"), ZoneOffset.UTC);
    }
}
