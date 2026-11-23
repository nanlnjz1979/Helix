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
 * {@link SwCandidatesClient} 的契约校验与错误映射测试。
 *
 * <p>用内存 HTTP server 模拟 stockdata：验证契约版本、错误响应、404 与
 * 非 2xx 的语义区分，以及候选字段（含可空数值）能完整解析。</p>
 */
class SwCandidatesClientTest {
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
        server.createContext("/api/stocks/sw/candidates", exchange -> {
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

    private SwCandidatesClient client() {
        return client(1_000_000, SwCandidatesClient.DEFAULT_CACHE_MAX_ENTRIES);
    }

    private SwCandidatesClient client(long maxBytes, long cacheEntries) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/api/stocks/sw/candidates");
        return new SwCandidatesClient(base, Duration.ofSeconds(5), maxBytes,
                Duration.ofSeconds(60), cacheEntries, new ObjectMapper());
    }

    private SwCandidatesSnapshot fetch(SwCandidatesClient client) {
        return client.fetch("2", "2026-11-20", 70.0, 15.0, 0.4,
                true, true, false, false);
    }

    @Test
    void parsesIndustriesAndCandidateEvidence() {
        SwCandidatesSnapshot snapshot = fetch(client());

        assertThat(snapshot.asOf()).isEqualTo("2026-11-20");
        assertThat(snapshot.industries()).hasSize(1);
        assertThat(snapshot.industries().get(0).name()).isEqualTo("半导体");
        assertThat(snapshot.industries().get(0).phase()).isEqualTo("预热");

        assertThat(snapshot.stocks()).hasSize(2);
        SwCandidateStock first = snapshot.stocks().get(0);
        assertThat(first.code()).isEqualTo("300308");
        assertThat(first.name()).isEqualTo("中际旭创");
        assertThat(first.industry()).isEqualTo("半导体");
        assertThat(first.group()).isEqualTo("notCrowded");
        assertThat(first.return20()).isEqualTo(6.2);
        assertThat(first.selfTurnoverQuantile()).isEqualTo(38.0);
        assertThat(first.rules().notCrowded()).isTrue();
        assertThat(first.rules().relStrong()).isFalse();
        assertThat(first.overheated()).isFalse();
    }

    @Test
    void keepsMissingNumericFieldsNullInsteadOfZero() {
        SwCandidatesSnapshot snapshot = fetch(client());

        SwCandidateStock second = snapshot.stocks().get(1);
        assertThat(second.return20()).isNull();
        assertThat(second.selfTurnoverQuantile()).isNull();
        assertThat(second.singleDayShare()).isNull();
        assertThat(second.roe()).isNull();
        assertThat(second.operatingCashFlow()).isNull();
        assertThat(second.overheated()).isTrue();
        assertThat(second.group()).isEqualTo("overheated");
    }

    @Test
    void parsesSummaryAndThresholds() {
        SwCandidatesSnapshot snapshot = fetch(client());

        assertThat(snapshot.summary().candidateCount()).isEqualTo(142);
        assertThat(snapshot.summary().overheatedCount()).isEqualTo(23);
        assertThat(snapshot.summary().returnedCount()).isEqualTo(2);
        assertThat(snapshot.thresholds().selfQuantileMax()).isEqualTo(70.0);
        assertThat(snapshot.thresholds().enableNotCrowded()).isTrue();
        assertThat(snapshot.thresholds().enableFundamental()).isFalse();
    }

    @Test
    void serializesFieldsWithTheNamesTheFrontendReads() throws Exception {
        SwCandidatesSnapshot snapshot = fetch(client());

        String json = new ObjectMapper().writeValueAsString(snapshot);
        assertThat(json).contains("\"asOf\":\"2026-11-20\"");
        assertThat(json).contains("\"candidateCount\":142");
        assertThat(json).contains("\"selfTurnoverQuantile\":38.0");
        assertThat(json).contains("\"industryPhase\":\"预热\"");
        assertThat(json).contains("\"enableNotCrowded\":true");
    }

    @Test
    void forwardsAllFiltersAsQueryParameters() {
        fetch(client());

        assertThat(lastQuery.get())
                .contains("level=2")
                .contains("date=2026-11-20")
                .contains("selfQuantileMax=70.0")
                .contains("relStrengthMin=15.0")
                .contains("singleDayShareMax=0.4")
                .contains("enableNotCrowded=true")
                .contains("enableModerateGain=true")
                .contains("enableFundamental=false")
                .contains("enableRelStrong=false");
    }

    @Test
    void maps404ToNotFoundInsteadOfUnavailable() {
        response.set(new Response(404, "{}"));

        assertThat(catchThrowable(() -> fetch(client())))
                .isInstanceOf(SwCandidatesNotFoundException.class)
                .hasMessageContaining("没有可用");
    }

    @Test
    void rejectsMismatchedContractVersion() {
        response.set(new Response(200, "{\"contractVersion\":\"9.9.9\",\"success\":true}"));

        assertThat(catchThrowable(() -> fetch(client())))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("契约版本不匹配");
    }

    @Test
    void mapsErrorResponseToUnavailable() {
        response.set(new Response(200,
                "{\"contractVersion\":\"1.1.0\",\"success\":false,"
                        + "\"code\":\"SW_CANDIDATES_UNAVAILABLE\",\"message\":\"暂不可用\"}"));

        assertThat(catchThrowable(() -> fetch(client())))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("SW_CANDIDATES_UNAVAILABLE");
    }

    @Test
    void mapsNon2xxToUnavailable() {
        response.set(new Response(503, "{}"));

        assertThat(catchThrowable(() -> fetch(client())))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("HTTP 503");
    }

    @Test
    void rejectsPayloadWithoutSummary() {
        response.set(new Response(200,
                "{\"contractVersion\":\"1.1.0\",\"success\":true,\"asOf\":\"2026-11-20\"}"));

        assertThat(catchThrowable(() -> fetch(client())))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("summary");
    }

    @Test
    void rejectsOversizedPayloadWhileReading() {
        assertThat(catchThrowable(() -> fetch(client(100, 32))))
                .isInstanceOf(SwCongestionUnavailableException.class)
                .hasMessageContaining("超过大小上限");
    }

    @Test
    void cachesSuccessfulResponseWithinTtl() {
        SwCandidatesClient client = client();

        fetch(client);
        fetch(client);

        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void cacheKeyIncludesEveryFilter() {
        SwCandidatesClient client = client();

        fetch(client);
        client.fetch("2", "2026-11-20", 70.0, 15.0, 0.4,
                true, true, true, false);

        assertThat(requestCount.get()).isEqualTo(2);
    }

    @Test
    void evictsLeastRecentlyUsedEntryWhenCacheIsFull() {
        SwCandidatesClient client = client(1_000_000, 1);

        fetch(client);
        client.fetch("2", "2026-11-20", 60.0, 15.0, 0.4,
                true, true, false, false);
        fetch(client);

        assertThat(requestCount.get()).isEqualTo(3);
    }

    private static final String SUCCESS_BODY = """
            {
              "contractVersion": "1.1.0",
              "success": true,
              "market": "CN_A",
              "asOf": "2026-11-20",
              "industries": [
                {
                  "name": "半导体", "indexCode": "801702", "phase": "预热",
                  "congestion": 30.2, "momentum20": 4.1
                }
              ],
              "stocks": [
                {
                  "code": "300308", "name": "中际旭创", "industry": "半导体",
                  "industryCode": "801702", "industryPhase": "预热",
                  "industryCongestion": 30.2, "return20": 6.2,
                  "relStrength": -1.8, "selfTurnoverQuantile": 38.0,
                  "singleDayShare": 0.2, "amount20": 1800000000.0,
                  "roe": 0.12, "operatingCashFlow": 100000000.0,
                  "rules": {"notCrowded": true, "moderateGain": true,
                            "fundamental": true, "relStrong": false},
                  "overheated": false, "group": "notCrowded"
                },
                {
                  "code": "300309", "name": "吉艾科技", "industry": "半导体",
                  "industryCode": "801702", "industryPhase": "预热",
                  "industryCongestion": 30.2, "return20": null,
                  "relStrength": 0.0, "selfTurnoverQuantile": null,
                  "singleDayShare": null, "amount20": 0.0,
                  "roe": null, "operatingCashFlow": null,
                  "rules": {"notCrowded": false, "moderateGain": true,
                            "fundamental": false, "relStrong": false},
                  "overheated": true, "group": "overheated"
                }
              ],
              "summary": {
                "industryCount": 5, "studyIndustryCount": 3,
                "candidateCount": 142, "overheatedCount": 23, "returnedCount": 2
              },
              "thresholds": {
                "selfQuantileMax": 70.0, "relStrengthMin": 15.0,
                "singleDayShareMax": 0.4, "enableNotCrowded": true,
                "enableModerateGain": true, "enableFundamental": false,
                "enableRelStrong": false
              }
            }
            """;
}
