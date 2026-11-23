package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link SwConstituentDailyClient} 的契约校验、查询参数与缓存测试。
 *
 * <p>用内存 HTTP server 模拟 stockdata，验证响应体解析、路径参数拼接、
 * 契约版本不符、404 与缓存命中。</p>
 */
class SwConstituentDailyClientTest {
    private HttpServer server;
    private AtomicReference<Response> response;
    private AtomicReference<String> lastPath;
    private AtomicReference<String> lastQuery;
    private AtomicInteger requestCount;

    private record Response(int status, String body) {
    }

    @BeforeEach
    void setUp() throws IOException {
        response = new AtomicReference<>(new Response(200, SUCCESS_BODY));
        lastPath = new AtomicReference<>("");
        lastQuery = new AtomicReference<>("");
        requestCount = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/stocks/sw/constituents", exchange -> {
            requestCount.incrementAndGet();
            lastPath.set(exchange.getRequestURI().getPath());
            lastQuery.set(exchange.getRequestURI().getRawQuery());
            Response configured = response.get();
            respond(exchange, configured.status(), configured.body());
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] payload = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        exchange.getResponseBody().write(payload);
        exchange.close();
    }

    private SwConstituentDailyClient client() {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/api/stocks/sw/constituents");
        return new SwConstituentDailyClient(base, Duration.ofSeconds(5), 1_000_000,
                Duration.ofSeconds(60), 32, new ObjectMapper());
    }

    @Test
    void parsesSeries() {
        SwConstituentDaily daily = client().fetch("603696", 30, "2026-11-20");

        assertThat(daily.code()).isEqualTo("603696");
        assertThat(daily.name()).isEqualTo("安记食品");
        assertThat(daily.date()).isEqualTo("2026-11-20");
        assertThat(daily.adjust()).isEqualTo("qfq");
        assertThat(daily.series()).hasSize(2);
        SwConstituentDailyBar first = daily.series().get(0);
        assertThat(first.date()).isEqualTo("2026-11-19");
        assertThat(first.close()).isEqualTo(26.9);
        assertThat(first.volume()).isEqualTo(12038669L);
        assertThat(first.turnover()).isEqualTo(0.051185);
    }

    @Test
    void buildsPathAndQuery() {
        client().fetch("603696", 30, "2026-11-20");

        assertThat(lastPath.get()).isEqualTo("/api/stocks/sw/constituents/603696/daily");
        assertThat(lastQuery.get()).contains("days=30").contains("end=2026-11-20");
    }

    @Test
    void omitsOptionalParameters() {
        client().fetch("603696", null, null);

        assertThat(lastPath.get()).isEqualTo("/api/stocks/sw/constituents/603696/daily");
        assertThat(lastQuery.get()).isNullOrEmpty();
    }

    @Test
    void cachesSuccessfulResponses() {
        SwConstituentDailyClient client = client();
        client.fetch("603696", 30, null);
        client.fetch("603696", 30, null);

        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void differentDaysAreCachedSeparately() {
        SwConstituentDailyClient client = client();
        client.fetch("603696", 30, null);
        client.fetch("603696", 60, null);

        assertThat(requestCount.get()).isEqualTo(2);
    }

    @Test
    void rejectsContractVersionMismatch() {
        response.set(new Response(200, SUCCESS_BODY.replace("\"1.0.0\"", "\"9.9.9\"")));

        assertThatThrownBy(() -> client().fetch("603696", 30, null))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("契约版本不匹配");
    }

    @Test
    void rejectsEmptySeries() {
        response.set(new Response(200, """
                {"contractVersion":"1.0.0","success":true,"market":"CN_A",
                 "code":"603696","name":"安记食品","date":"2026-11-20","adjust":"qfq","series":[]}
                """));

        assertThatThrownBy(() -> client().fetch("603696", 30, null))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("序列为空");
    }

    @Test
    void maps404ToNotFound() {
        response.set(new Response(404, """
                {"contractVersion":"1.0.0","success":false,
                 "code":"STOCK_DAILY_SERIES_NOT_FOUND","message":"没有行情"}
                """));

        assertThatThrownBy(() -> client().fetch("603696", 30, null))
                .isInstanceOf(SwConstituentsNotFoundException.class);
    }

    @Test
    void mapsServerErrorToUnavailable() {
        response.set(new Response(500, "boom"));

        assertThatThrownBy(() -> client().fetch("603696", 30, null))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void enforcesResponseSizeLimit() {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/api/stocks/sw/constituents");
        SwConstituentDailyClient client = new SwConstituentDailyClient(base, Duration.ofSeconds(5),
                10, Duration.ofSeconds(60), 32, new ObjectMapper());

        assertThatThrownBy(() -> client.fetch("603696", 30, null))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("大小上限");
    }

    @Test
    void serviceNormalizesInputs() {
        assertThat(SwConstituentDailyService.normalizeCode(" 603696 ")).isEqualTo("603696");
        assertThat(SwConstituentDailyService.normalizeDays(null)).isNull();
        assertThat(SwConstituentDailyService.normalizeDays(10)).isEqualTo(10);
        assertThat(SwConstituentDailyService.normalizeDays(500)).isEqualTo(250);
        assertThat(SwConstituentDailyService.normalizeEnd("2026-11-20")).isEqualTo("2026-11-20");
        assertThat(SwConstituentDailyService.normalizeEnd(null)).isNull();

        assertThatThrownBy(() -> SwConstituentDailyService.normalizeCode("abc"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SwConstituentDailyService.normalizeCode("12345"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SwConstituentDailyService.normalizeDays(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SwConstituentDailyService.normalizeEnd("2026/11/20"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final String SUCCESS_BODY = """
            {
              "contractVersion": "1.0.0",
              "success": true,
              "market": "CN_A",
              "code": "603696",
              "name": "安记食品",
              "date": "2026-11-20",
              "adjust": "qfq",
              "series": [
                {
                  "date": "2026-11-19", "open": 26.1, "high": 27.2, "low": 25.3,
                  "close": 26.9, "volume": 12038669, "amount": 132033821.0, "turnover": 0.051185
                },
                {
                  "date": "2026-11-20", "open": 26.08, "high": 27.19, "low": 25.34,
                  "close": 25.35, "volume": 11000000, "amount": 120000000.0, "turnover": 0.0468
                }
              ]
            }
            """;
}
