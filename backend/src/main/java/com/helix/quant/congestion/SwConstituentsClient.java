package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * stockdata 申万行业成分股只读接口的 HTTP 适配层。
 *
 * <p>职责：超时、响应大小上限、契约版本与体结构校验、成功响应 TTL 缓存。
 * 指标口径（当日 / 5 日 / 20 日涨跌幅）完全由 stockdata 计算，Helix 只做
 * 透传与校验，避免两处算法漂移。</p>
 */
@Component
public class SwConstituentsClient {
    static final String CONTRACT_VERSION = "1.0.0";
    static final long DEFAULT_CACHE_MAX_ENTRIES = 32;

    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final long maxResponseBytes;
    private final Duration cacheTtl;
    private final ObjectMapper objectMapper;
    private final Map<String, CacheEntry> successCache;

    @Autowired
    public SwConstituentsClient(
            @Value("${helix.congestion.sw-constituents.base-url}") String baseUrl,
            @Value("${helix.congestion.sw-constituents.request-timeout-ms:5000}") long requestTimeoutMs,
            @Value("${helix.congestion.sw-constituents.max-response-bytes:4194304}") long maxResponseBytes,
            @Value("${helix.congestion.sw-constituents.cache-ttl-seconds:300}") long cacheTtlSeconds,
            @Value("${helix.congestion.sw-constituents.cache-max-entries:32}") long cacheMaxEntries,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)), Duration.ofMillis(requestTimeoutMs),
                maxResponseBytes, Duration.ofSeconds(cacheTtlSeconds), cacheMaxEntries, objectMapper);
    }

    public SwConstituentsClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                                Duration cacheTtl, ObjectMapper objectMapper) {
        this(baseUri, requestTimeout, maxResponseBytes, cacheTtl,
                DEFAULT_CACHE_MAX_ENTRIES, objectMapper);
    }

    public SwConstituentsClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                                Duration cacheTtl, long cacheMaxEntries, ObjectMapper objectMapper) {
        this.baseUri = baseUri;
        this.client = HttpClient.newBuilder().connectTimeout(requestTimeout).build();
        this.requestTimeout = requestTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.cacheTtl = cacheTtl;
        this.objectMapper = objectMapper;
        final int boundedSize = (int) Math.max(1, cacheMaxEntries);
        // 行业名是有限的当前快照，但仍设 LRU 上限，避免异常调用把堆撑大。
        this.successCache = Collections.synchronizedMap(
                new LinkedHashMap<>(16, 0.75f, true) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                        return size() > boundedSize;
                    }
                });
    }

    /**
     * 读取行业成分股快照。
     *
     * @param level    行业层级：1 / 2
     * @param industry 行业中文名
     * @param end      可选截止日（YYYY-MM-DD）；null 表示 stockdata 使用当天
     */
    public SwConstituentsSnapshot fetch(String level, String industry, String end) {
        String cacheKey = level + "|" + industry + "|" + (end == null ? "" : end);
        CacheEntry cached = successCache.get(cacheKey);
        if (cached != null) {
            if (cached.expiresAt().isAfter(Instant.now())) {
                return cached.snapshot();
            }
            successCache.remove(cacheKey);
        }
        SwConstituentsSnapshot snapshot = doFetch(level, industry, end);
        successCache.put(cacheKey, new CacheEntry(snapshot, Instant.now().plus(cacheTtl)));
        return snapshot;
    }

    private SwConstituentsSnapshot doFetch(String level, String industry, String end) {
        StringBuilder uri = new StringBuilder(baseUri.toString())
                .append("?level=").append(encode(level))
                .append("&industry=").append(encode(industry));
        if (end != null && !end.isBlank()) {
            uri.append("&end=").append(encode(end));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(uri.toString()))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException exception) {
            throw new SwConstituentsUnavailableException(
                    "申万行业成分股请求失败: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SwConstituentsUnavailableException("申万行业成分股请求被中断", exception);
        }
        if (response.statusCode() == 404) {
            closeQuietly(response.body());
            throw new SwConstituentsNotFoundException("申万行业或行情不存在");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            closeQuietly(response.body());
            throw new SwConstituentsUnavailableException(
                    "申万行业成分股返回 HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            byte[] payload = readLimited(body, maxResponseBytes);
            JsonNode root = objectMapper.readTree(payload);
            if (!CONTRACT_VERSION.equals(root.path("contractVersion").asText(null))) {
                throw new SwConstituentsUnavailableException("申万行业成分股契约版本不匹配");
            }
            if (!root.path("success").asBoolean(false)) {
                throw new SwConstituentsUnavailableException(
                        "申万行业成分股返回错误: " + root.path("code").asText(null));
            }
            return parse(root);
        } catch (SwConstituentsUnavailableException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new SwConstituentsUnavailableException("申万行业成分股响应解析失败", exception);
        }
    }

    static SwConstituentsSnapshot parse(JsonNode root) {
        JsonNode summaryNode = root.path("summary");
        if (!summaryNode.isObject()) {
            throw new SwConstituentsUnavailableException("申万行业成分股缺少 summary 字段");
        }
        List<SwConstituentStock> stocks = new ArrayList<>();
        for (JsonNode node : root.path("stocks")) {
            stocks.add(SwConstituentStock.from(node));
        }
        if (stocks.isEmpty()) {
            throw new SwConstituentsUnavailableException("申万行业成分股列表为空");
        }
        return new SwConstituentsSnapshot(
                root.path("date").asText(""),
                root.path("level").asText(""),
                root.path("industry").asText(""),
                root.path("parent").asText(""),
                root.path("constituentCount").asInt(0),
                root.path("quotedCount").asInt(0),
                SwConstituentSummary.from(summaryNode),
                stocks);
    }

    /** 边读边限，避免先把超大响应整体读进内存。 */
    private static byte[] readLimited(InputStream body, long limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = body.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                throw new SwConstituentsUnavailableException("申万行业成分股响应超过大小上限");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static void closeQuietly(InputStream body) {
        if (body == null) {
            return;
        }
        try {
            body.close();
        } catch (IOException ignored) {
            // 关闭失败不影响已经确定的错误响应。
        }
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String trimmed = baseUrl == null ? "" : baseUrl.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("申万行业成分股接口地址不能为空");
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record CacheEntry(SwConstituentsSnapshot snapshot, Instant expiresAt) {
    }
}
