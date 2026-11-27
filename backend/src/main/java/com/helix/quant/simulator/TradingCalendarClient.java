package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * stockdata 逐日交易日历接口的只读 HTTP 适配层。
 *
 * <p>职责：超时、响应体大小上限、契约版本与体结构校验、逐日连续性/无重复校验、成功响应 TTL 缓存。
 * 任何客户端错误、非 2xx、契约不符、快照冲突、日期缺口都统一转为
 * {@link SimulatorTradingCalendarException}（不缓存错误响应）。</p>
 */
@Component
public class TradingCalendarClient {
    private static final Logger log = LoggerFactory.getLogger(TradingCalendarClient.class);
    static final String CONTRACT_VERSION = "1.0.0";

    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final long maxResponseBytes;
    private final Duration cacheTtl;
    private final ObjectMapper objectMapper;
    private final Map<String, CacheEntry> successCache = new ConcurrentHashMap<>();

    /** Spring 构造注入入口；下方 URI/Duration 构造函数供测试传入内存实现，故必须显式标注。 */
    @Autowired
    public TradingCalendarClient(
            @Value("${helix.simulator.trading-calendar.base-url}") String baseUrl,
            @Value("${helix.simulator.trading-calendar.request-timeout-ms:3000}") long requestTimeoutMs,
            @Value("${helix.simulator.trading-calendar.max-response-bytes:1048576}") long maxResponseBytes,
            @Value("${helix.simulator.trading-calendar.cache-ttl-seconds:300}") long cacheTtlSeconds,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)), Duration.ofMillis(requestTimeoutMs),
                maxResponseBytes, Duration.ofSeconds(cacheTtlSeconds), objectMapper);
    }

    public TradingCalendarClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                                Duration cacheTtl, ObjectMapper objectMapper) {
        this.baseUri = baseUri;
        this.client = HttpClient.newBuilder().connectTimeout(requestTimeout).build();
        this.requestTimeout = requestTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.cacheTtl = cacheTtl;
        this.objectMapper = objectMapper;
    }

    /** 读取 [start, end] 区间内逐日日历（含端点，按日期升序无缺口无重复）。 */
    public TradingCalendarPage fetch(String market, java.time.LocalDate start, java.time.LocalDate end,
                                    String snapshotId) {
        String cacheKey = market + "|" + start + "|" + end + "|" + (snapshotId == null ? "" : snapshotId);
        CacheEntry cached = successCache.get(cacheKey);
        if (cached != null && cached.expiresAt.isAfter(Instant.now())) {
            return cached.page;
        }
        TradingCalendarPage page = doFetch(market, start, end, snapshotId);
        successCache.put(cacheKey, new CacheEntry(page, Instant.now().plus(cacheTtl)));
        return page;
    }

    private TradingCalendarPage doFetch(String market, java.time.LocalDate start, java.time.LocalDate end,
                                       String snapshotId) {
        if (market == null || !market.equals("CN_A")) {
            throw new SimulatorTradingCalendarException("交易日历仅支持市场 CN_A");
        }
        StringBuilder uri = new StringBuilder(baseUri + "market=" + market
                + "&start=" + start + "&end=" + end);
        if (snapshotId != null) {
            uri.append("&snapshotId=").append(snapshotId);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(uri.toString()))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException exception) {
            throw new SimulatorTradingCalendarException("交易日历请求失败: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SimulatorTradingCalendarException("交易日历请求被中断", exception);
        }
        if (response.statusCode() == 422) {
            // stockdata 契约：请求区间超出已发布快照覆盖范围时返回 422 且不返回部分数据。
            // 这是"超覆盖"而非"服务不可用"，必须映射成 OUT_OF_COVERAGE，否则前端/日志会把
            // 覆盖边界问题误报成日历服务故障。
            throw new SimulatorTradingCalendarException(
                    "交易日历请求日期超出已发布快照覆盖范围（HTTP 422）", "OUT_OF_COVERAGE");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new SimulatorTradingCalendarException(
                    "交易日历返回 HTTP " + response.statusCode());
        }
        if (response.body() != null && response.body().length() > maxResponseBytes) {
            throw new SimulatorTradingCalendarException("交易日历响应超过大小上限");
        }
        try {
            JsonNode root = objectMapper.readTree(response.body());
            if (!CONTRACT_VERSION.equals(root.path("contractVersion").asText(null))) {
                throw new SimulatorTradingCalendarException("交易日历契约版本不匹配");
            }
            if (!root.path("success").asBoolean(false)) {
                throw new SimulatorTradingCalendarException(
                        "交易日历返回错误: " + root.path("code").asText(null));
            }
            String returnedSnapshot = root.path("snapshotId").asText(null);
            List<TradingDay> days = parseDays(root.path("days"));
            validateContiguity(days, start, end);
            return new TradingCalendarPage(returnedSnapshot, days);
        } catch (SimulatorTradingCalendarException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new SimulatorTradingCalendarException("交易日历响应解析失败", exception);
        }
    }

    static List<TradingDay> parseDays(JsonNode daysNode) {
        if (daysNode == null || !daysNode.isArray()) {
            throw new SimulatorTradingCalendarException("交易日历 days 字段缺失或非法");
        }
        List<TradingDay> days = new ArrayList<>();
        for (JsonNode node : daysNode) {
            String dateText = node.path("date").asText(null);
            if (dateText == null) {
                throw new SimulatorTradingCalendarException("交易日历缺少 date 字段");
            }
            java.time.LocalDate date;
            try {
                date = java.time.LocalDate.parse(dateText);
            } catch (RuntimeException exception) {
                throw new SimulatorTradingCalendarException("交易日历 date 格式非法: " + dateText);
            }
            String state = node.path("state").asText(null);
            if (!"open".equals(state) && !"closed".equals(state) && !"unknown".equals(state)) {
                throw new SimulatorTradingCalendarException("交易日历 state 非法: " + state);
            }
            boolean projected = node.path("projected").asBoolean(false);
            if (projected) {
                state = "unknown";
            }
            days.add(new TradingDay(date, state));
        }
        return days;
    }

    static void validateContiguity(List<TradingDay> days, java.time.LocalDate start, java.time.LocalDate end) {
        int expected = (int) (end.toEpochDay() - start.toEpochDay()) + 1;
        if (days.size() != expected) {
            throw new SimulatorTradingCalendarException(
                    "交易日历日期不连续：期望 " + expected + " 天，实际 " + days.size() + " 天");
        }
        java.time.LocalDate cursor = start;
        for (TradingDay day : days) {
            if (!day.date().equals(cursor)) {
                throw new SimulatorTradingCalendarException("交易日历日期不连续或存在重复");
            }
            cursor = cursor.plusDays(1);
        }
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("交易日历地址不能为空");
        }
        return baseUrl.endsWith("?") ? baseUrl : (baseUrl.endsWith("&") ? baseUrl : baseUrl + (baseUrl.contains("?") ? "&" : "?"));
    }

    /** 一次查询返回的页面：固定快照 ID 与逐日状态。 */
    public record TradingCalendarPage(String snapshotId, List<TradingDay> days) {
    }

    /** 单日交易日历状态。 */
    public record TradingDay(java.time.LocalDate date, String state) {
    }

    private record CacheEntry(TradingCalendarPage page, Instant expiresAt) {
    }
}
