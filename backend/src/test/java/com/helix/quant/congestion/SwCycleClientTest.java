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
 * {@link SwCycleClient} 的契约校验与错误映射测试。
 *
 * <p>用内存 HTTP server 模拟 stockdata：验证契约版本不符、错误响应、
 * 非 2xx 都会变成 {@link SwCongestionUnavailableException}，且成功响应能
 * 正确解析出行业状态。</p>
 */
class SwCycleClientTest {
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
        server.createContext("/api/stocks/sw/cycle", exchange -> {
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

    private SwCycleClient client() {
        return client(1_000_000, SwCycleClient.DEFAULT_CACHE_MAX_ENTRIES);
    }

    private SwCycleClient client(long maxBytes, long cacheEntries) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/api/stocks/sw/cycle");
        return new SwCycleClient(base, Duration.ofSeconds(5), maxBytes,
                Duration.ofSeconds(60), cacheEntries, new ObjectMapper());
    }

    @Test
    void parsesIndustriesFromSuccessPayload() {
        SwCycleSnapshot snapshot = client().fetch("2", 30);

        assertThat(snapshot.coverageEnd()).isEqualTo("2026-11-18");
        assertThat(snapshot.dates()).hasSize(2);
        assertThat(snapshot.levels()).containsKey("2");
        SwCycleIndustry media = snapshot.levels().get("2").get(0);
        assertThat(media.name()).isEqualTo("影视院线");
        assertThat(media.phase()).isEqualTo("退潮");
        assertThat(media.congestion()).isEqualTo(97.35);
        assertThat(media.momentum20()).isEqualTo(-6.42);
        assertThat(media.return5()).isEqualTo(-3.11);
    }

    @Test
    void keepsUncomputableReturnsAsNull() {
        SwCycleSnapshot snapshot = client().fetch("2", 30);

        SwCycleIndustry unknown = snapshot.levels().get("2").get(1);
        assertThat(unknown.phase()).isEqualTo("未知");
        assertThat(unknown.momentum20()).isNull();
        assertThat(unknown.return5()).isNull();
        assertThat(unknown.return20()).isNull();
    }

    @Test
    void parsesPerDayPhaseSeries() {
        // 热力图要按日上色，所以逐日状态序列必须解析出来；
        // 若拍平或换成对象，前端会静默渲染出一片空格。
        SwCycleSnapshot snapshot = client().fetch("2", 30);

        SwCycleIndustry media = snapshot.levels().get("2").get(0);
        assertThat(media.phaseSeries()).hasSize(2);
        assertThat(media.phaseSeries().get(0).index()).isZero();
        assertThat(media.phaseSeries().get(0).phase()).isEqualTo("主升");
        assertThat(media.phaseSeries().get(1).phase()).isEqualTo("退潮");
        assertThat(media.congestionSeries()).hasSize(2);
        assertThat(media.congestionSeries().get(1).value()).isEqualTo(97.35);
    }

    @Test
    void serializesSeriesPointsAsIndexValueArrays() throws Exception {
        // 契约要求点位是 [下标, 值] 二元数组；序列化成对象时前端
        // 按下标读不到点位，热力图会整片空白且没有任何报错。
        SwCycleSnapshot snapshot = client().fetch("2", 30);

        String json = new ObjectMapper().writeValueAsString(snapshot);
        assertThat(json).contains("\"phaseSeries\":[[0,\"主升\"],[1,\"退潮\"]]");
        assertThat(json).contains("\"congestionSeries\":[[0,98.12],[1,97.35]]");
    }

    @Test
    void missingSeriesFieldsFallBackToEmptyLists() {
        // 旧版契约没有序列字段时不能让解析崩掉，热力图显示为空即可。
        response.set(new Response(200, """
                {
                  "contractVersion": "1.1.0",
                  "success": true,
                  "coverageEnd": "2026-11-18",
                  "dates": ["2026-11-18"],
                  "levels": {
                    "2": [
                      {
                        "name": "影视院线", "indexCode": "801766", "date": "2026-11-18",
                        "phase": "退潮", "congestion": 97.35,
                        "momentum20": -6.42, "return5": -3.11, "return20": -6.42
                      }
                    ]
                  }
                }
                """));

        SwCycleSnapshot snapshot = client().fetch("2", 30);

        SwCycleIndustry media = snapshot.levels().get("2").get(0);
        assertThat(media.phaseSeries()).isEmpty();
        assertThat(media.congestionSeries()).isEmpty();
    }

    @Test
    void forwardsLevelAndDaysAsQueryParameters() {
        client().fetch("1", 60);

        assertThat(lastQuery.get()).contains("level=1").contains("days=60");
    }

    @Test
    void rejectsMismatchedContractVersion() {
        response.set(new Response(200, "{\"contractVersion\":\"9.9.9\",\"success\":true}"));

        assertThat(catchThrowable(() -> client().fetch("2", 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("契约版本不匹配");
    }

    @Test
    void mapsErrorResponseToUnavailable() {
        response.set(new Response(200,
                "{\"contractVersion\":\"1.1.0\",\"success\":false,"
                        + "\"code\":\"SW_CYCLE_UNAVAILABLE\",\"message\":\"暂不可用\"}"));

        assertThat(catchThrowable(() -> client().fetch("2", 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("SW_CYCLE_UNAVAILABLE");
    }

    @Test
    void mapsNon2xxToUnavailable() {
        response.set(new Response(503, "{}"));

        assertThat(catchThrowable(() -> client().fetch("2", 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("HTTP 503");
    }

    @Test
    void rejectsPayloadWithoutDateAxis() {
        response.set(new Response(200,
                "{\"contractVersion\":\"1.1.0\",\"success\":true,\"dates\":[],\"levels\":{}}"));

        assertThat(catchThrowable(() -> client().fetch("2", 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("缺少日期轴");
    }

    @Test
    void rejectsOversizedPayloadWhileReading() {
        assertThat(catchThrowable(() -> client(100, 32).fetch("2", 30)))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("超过大小上限");
    }

    @Test
    void cachesSuccessfulResponseWithinTtl() {
        SwCycleClient client = client();

        client.fetch("2", 30);
        client.fetch("2", 30);

        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void evictsLeastRecentlyUsedEntryWhenCacheIsFull() {
        SwCycleClient client = client(1_000_000, 1);

        client.fetch("2", 30);
        client.fetch("2", 60);
        client.fetch("2", 30);

        assertThat(requestCount.get()).isEqualTo(3);
    }

    private static final String SUCCESS_BODY = """
            {
              "contractVersion": "1.1.0",
              "success": true,
              "market": "CN_A",
              "coverageEnd": "2026-11-18",
              "dates": ["2026-11-17", "2026-11-18"],
              "levels": {
                "2": [
                  {
                    "name": "影视院线", "indexCode": "801766", "date": "2026-11-18",
                    "phase": "退潮", "congestion": 97.35,
                    "momentum20": -6.42, "return5": -3.11, "return20": -6.42,
                    "phaseSeries": [[0, "主升"], [1, "退潮"]],
                    "congestionSeries": [[0, 98.12], [1, 97.35]]
                  },
                  {
                    "name": "渔业", "indexCode": null, "date": "2026-11-18",
                    "phase": "未知", "congestion": 41.02,
                    "momentum20": null, "return5": null, "return20": null,
                    "phaseSeries": [[0, "未知"], [1, "未知"]],
                    "congestionSeries": [[0, 40.1], [1, 41.02]]
                  }
                ]
              }
            }
            """;
}

