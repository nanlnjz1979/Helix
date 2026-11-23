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
 * {@link SwCongestionClient} 的契约校验与错误映射测试。
 *
 * <p>用内存 HTTP server 模拟 stockdata：验证契约版本不符、错误响应、
 * 非 2xx 都会变成 {@link SwCongestionUnavailableException}，且成功响应能
 * 正确解析成两级矩阵。</p>
 */
class SwCongestionClientTest {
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
        server.createContext("/api/stocks/sw/congestion", exchange -> {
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

    private SwCongestionClient client() {
        return client(1_000_000, SwCongestionClient.DEFAULT_CACHE_MAX_ENTRIES);
    }

    private SwCongestionClient client(long maxBytes, long cacheEntries) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/api/stocks/sw/congestion");
        return new SwCongestionClient(base, Duration.ofSeconds(5), maxBytes,
                Duration.ofSeconds(60), cacheEntries, new ObjectMapper());
    }

    @Test
    void parsesBothLevelsFromSuccessPayload() {
        SwCongestionMatrix matrix = client().fetch(null, 30);

        assertThat(matrix.dates()).hasSize(2);
        assertThat(matrix.levels()).containsKeys("1", "2");
        assertThat(matrix.levels().get("1")).hasSize(1);
        SwCongestionIndustry media = matrix.levels().get("2").get(0);
        assertThat(media.name()).isEqualTo("影视院线");
        assertThat(media.parent()).isEqualTo("传媒");
        assertThat(media.constituentCount()).isEqualTo(19);
        assertThat(media.latestTurnoverRateFQuantile()).isEqualTo(99.74);
        assertThat(media.turnoverRateFQuantile()).hasSize(2);
        assertThat(media.turnoverRateFQuantile().get(0).index()).isZero();
        assertThat(media.turnoverRateFQuantile().get(1).value()).isEqualTo(99.74);
    }

    @Test
    void forwardsLevelAndDaysAsQueryParameters() {
        client().fetch("2", 60);

        assertThat(lastQuery.get()).contains("level=2").contains("days=60");
    }

    @Test
    void rejectsMismatchedContractVersion() {
        response.set(new Response(200, "{\"contractVersion\":\"9.9.9\",\"success\":true}"));

        assertThat(catchThrowable(() -> client().fetch(null, 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("契约版本不匹配");
    }

    @Test
    void mapsErrorResponseToUnavailable() {
        response.set(new Response(200,
                "{\"contractVersion\":\"1.0.0\",\"success\":false,"
                        + "\"code\":\"SW_CONGESTION_UNAVAILABLE\",\"message\":\"暂不可用\"}"));

        assertThat(catchThrowable(() -> client().fetch(null, 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("SW_CONGESTION_UNAVAILABLE");
    }

    @Test
    void mapsNon2xxToUnavailable() {
        response.set(new Response(503, "{}"));

        assertThat(catchThrowable(() -> client().fetch(null, 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("HTTP 503");
    }

    @Test
    void rejectsPayloadWithoutDateAxis() {
        response.set(new Response(200,
                "{\"contractVersion\":\"1.0.0\",\"success\":true,\"dates\":[],\"levels\":{}}"));

        assertThat(catchThrowable(() -> client().fetch(null, 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("缺少日期轴");
    }

    @Test
    void rejectsOversizedPayloadWhileReading() {
        assertThat(catchThrowable(() -> client(100, 32).fetch(null, 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("超过大小上限");
    }

    @Test
    void cachesSuccessfulResponseWithinTtl() {
        SwCongestionClient client = client();

        client.fetch(null, 30);
        client.fetch(null, 30);

        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void evictsLeastRecentlyUsedEntryWhenCacheIsFull() {
        SwCongestionClient client = client(1_000_000, 1);

        client.fetch(null, 30);
        client.fetch(null, 60);
        client.fetch(null, 30);

        // 上限为 1：第二次请求淘汰第一条，第三次必须重新回源。
        assertThat(requestCount.get()).isEqualTo(3);
    }

    private static final String SUCCESS_BODY = """
            {
              "contractVersion": "1.0.0",
              "success": true,
              "market": "CN_A",
              "coverageStart": "2010-01-04",
              "coverageEnd": "2026-11-13",
              "dates": ["2026-11-12", "2026-11-13"],
              "levels": {
                "1": [{
                  "code": "L1:传媒", "name": "传媒", "level": "1", "parent": "",
                  "constituentCount": 129,
                  "latestTurnoverRate": 0.0736, "latestAmountRatio": 5.057,
                  "latestTurnoverRateFQuantile": 97.35,
                  "latestAmountCongestionQuantile": 89.09,
                  "series": {
                    "turnoverRateFQuantile": [[0, 91.42], [1, 97.35]],
                    "amountCongestionQuantile": [[0, 84.17], [1, 89.09]]
                  }
                }],
                "2": [{
                  "code": "L2:801766.SI", "name": "影视院线", "level": "2", "parent": "传媒",
                  "constituentCount": 19,
                  "latestTurnoverRate": 0.1193, "latestAmountRatio": 1.204,
                  "latestTurnoverRateFQuantile": 99.74,
                  "latestAmountCongestionQuantile": 94.96,
                  "series": {
                    "turnoverRateFQuantile": [[0, 97.11], [1, 99.74]],
                    "amountCongestionQuantile": [[0, 92.38], [1, 94.96]]
                  }
                }]
              }
            }
            """;
}
