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
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * {@link SwConstituentsClient} 的契约校验、查询参数与缓存测试。
 *
 * <p>用内存 HTTP server 模拟 stockdata，验证响应体解析、null 语义、
 * 契约版本不符、404/非 2xx 与缓存淘汰。</p>
 */
class SwConstituentsClientTest {
    private HttpServer server;
    private AtomicReference<Response> response;
    private AtomicReference<String> lastQuery;
    private AtomicInteger requestCount;

    private record Response(int status, String body) {
    }

    @BeforeEach
    void setUp() throws IOException {
        response = new AtomicReference<>(new Response(200, SUCCESS_BODY));
        lastQuery = new AtomicReference<>("");
        requestCount = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/stocks/sw/constituents", exchange -> {
            requestCount.incrementAndGet();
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

    private SwConstituentsClient client() {
        return client(1_000_000, SwConstituentsClient.DEFAULT_CACHE_MAX_ENTRIES);
    }

    private SwConstituentsClient client(long maxBytes, long cacheEntries) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/api/stocks/sw/constituents");
        return new SwConstituentsClient(base, Duration.ofSeconds(5), maxBytes,
                Duration.ofSeconds(60), cacheEntries, new ObjectMapper());
    }

    @Test
    void parsesStocksAndSummary() {
        SwConstituentsSnapshot snapshot = client().fetch("1", "家用电器", null);

        assertThat(snapshot.date()).isEqualTo("2026-11-20");
        assertThat(snapshot.industry()).isEqualTo("家用电器");
        assertThat(snapshot.constituentCount()).isEqualTo(93);
        assertThat(snapshot.quotedCount()).isEqualTo(92);
        assertThat(snapshot.summary().up()).isEqualTo(8);
        assertThat(snapshot.summary().down()).isEqualTo(84);
        assertThat(snapshot.summary().amount()).isEqualTo(318.7);
        assertThat(snapshot.summary().distribution()).hasSize(5);
        assertThat(snapshot.stocks()).hasSize(2);
    }

    @Test
    void parsesOneFiveAndTwentyDayReturns() {
        SwConstituentsSnapshot snapshot = client().fetch("1", "家用电器", null);

        SwConstituentStock rising = snapshot.stocks().get(0);
        assertThat(rising.code()).isEqualTo("002638");
        assertThat(rising.pct1d()).isEqualTo(8.21);
        assertThat(rising.pct5d()).isEqualTo(12.4);
        assertThat(rising.pct20d()).isEqualTo(30.1);
    }

    @Test
    void keepsUnavailableQuotesAsNull() {
        SwConstituentsSnapshot snapshot = client().fetch("1", "家用电器", null);

        SwConstituentStock suspended = snapshot.stocks().get(1);
        assertThat(suspended.close()).isNull();
        assertThat(suspended.amount()).isNull();
        assertThat(suspended.pct1d()).isNull();
        assertThat(suspended.pct5d()).isNull();
        assertThat(suspended.pct20d()).isNull();
    }

    @Test
    void forwardsLevelIndustryAndEndAsQueryParameters() {
        client().fetch("2", "小家电", "2026-11-20");

        assertThat(lastQuery.get())
                .contains("level=2")
                .contains("end=2026-11-20")
                .contains("industry=");
    }

    @Test
    void rejectsMismatchedContractVersion() {
        response.set(new Response(200, "{\"contractVersion\":\"9.9.9\",\"success\":true}"));

        assertThat(catchThrowable(() -> client().fetch("1", "家用电器", null)))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("契约版本不匹配");
    }

    @Test
    void maps404ToNotFound() {
        response.set(new Response(404, "{}"));

        assertThat(catchThrowable(() -> client().fetch("1", "不存在", null)))
                .isInstanceOf(SwConstituentsNotFoundException.class);
    }

    @Test
    void mapsNon2xxToUnavailable() {
        response.set(new Response(503, "{}"));

        assertThat(catchThrowable(() -> client().fetch("1", "家用电器", null)))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("HTTP 503");
    }

    @Test
    void rejectsOversizedPayloadWhileReading() {
        assertThat(catchThrowable(() -> client(100, 32).fetch("1", "家用电器", null)))
                .isInstanceOf(SwConstituentsUnavailableException.class)
                .hasMessageContaining("超过大小上限");
    }

    @Test
    void cachesSuccessfulResponseWithinTtl() {
        SwConstituentsClient client = client();

        client.fetch("1", "家用电器", null);
        client.fetch("1", "家用电器", null);

        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void evictsLeastRecentlyUsedEntryWhenCacheIsFull() {
        SwConstituentsClient client = client(1_000_000, 1);

        client.fetch("1", "家用电器", null);
        client.fetch("1", "传媒", null);
        client.fetch("1", "家用电器", null);

        assertThat(requestCount.get()).isEqualTo(3);
    }

    @Test
    void serviceRejectsInvalidArgumentsBeforeCallingStockdata() {
        SwConstituentsService service = new SwConstituentsService(null);

        assertThat(catchThrowable(() -> service.query("3", "家用电器", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(catchThrowable(() -> service.query("1", " ", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(catchThrowable(() -> service.query("1", "家用电器", "2026/11/20")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(requestCount.get()).isZero();
    }

    private static final String SUCCESS_BODY = """
            {
              "contractVersion": "1.0.0",
              "success": true,
              "market": "CN_A",
              "date": "2026-11-20",
              "level": "1",
              "industry": "家用电器",
              "parent": "",
              "constituentCount": 93,
              "quotedCount": 92,
              "summary": {
                "up": 8, "down": 84, "flat": 0, "noQuote": 1,
                "medianPct1d": -5.85, "avgPct1d": -5.27, "amount": 318.7,
                "distribution": [
                  {"label": "≤ -9%", "min": null, "max": -9.0, "count": 10},
                  {"label": "-9% ~ -5%", "min": -9.0, "max": -5.0, "count": 43},
                  {"label": "-5% ~ 0", "min": -5.0, "max": 0.0, "count": 31},
                  {"label": "0 ~ 5%", "min": 0.0, "max": 5.0, "count": 7},
                  {"label": "≥ 5%", "min": 5.0, "max": null, "count": 1}
                ]
              },
              "stocks": [
                {
                  "code": "002638", "name": "勤上股份", "close": 4.48,
                  "amount": 3.41, "pct1d": 8.21, "pct5d": 12.4, "pct20d": 30.1
                },
                {
                  "code": "000016", "name": "深康佳A", "close": null,
                  "amount": null, "pct1d": null, "pct5d": null, "pct20d": null
                }
              ]
            }
            """;
}
