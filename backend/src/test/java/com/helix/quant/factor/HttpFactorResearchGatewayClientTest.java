package com.helix.quant.factor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpFactorResearchGatewayClientTest {
    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/factor-research", exchange -> {
            byte[] body = "{\"code\":\"CONTRACT_VERSION_UNSUPPORTED\",\"message\":\"contractVersion: unsupported\"}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void preservesGatewayErrorCodeWhenSubmissionIsRejected() {
        HttpFactorResearchGatewayClient client = new HttpFactorResearchGatewayClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                HttpClient.newHttpClient(), Duration.ofSeconds(2), "test-secret",
                new ObjectMapper().findAndRegisterModules());

        assertThatThrownBy(() -> client.submit("fr_1", Map.of("contractVersion", "1.0.0")))
                .isInstanceOf(FactorGatewaySubmissionException.class)
                .hasMessageContaining("CONTRACT_VERSION_UNSUPPORTED");
    }
}
