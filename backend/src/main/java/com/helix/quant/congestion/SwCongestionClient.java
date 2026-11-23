package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * stockdata 申万行业拥挤度只读接口的 HTTP 适配层。
 *
 * <p>职责：超时、响应体大小上限、契约版本与体结构校验、成功响应 TTL 缓存。
 * 任何客户端错误、非 2xx、契约不符都统一转为 {@link SwCongestionUnavailableException}
 * （错误响应不缓存）。</p>
 *
 * <p>只做透传与校验，不在 Helix 侧重算指标：口径唯一事实来源是 stockdata
 * 的计算模块，Helix 复制一份算法必然出现两处口径漂移。</p>
 */
@Component
public class SwCongestionClient {
    private static final Logger log = LoggerFactory.getLogger(SwCongestionClient.class);
    static final String CONTRACT_VERSION = "1.0.0";
    /** 缓存条目上限：level 只有 3 种、days 被夹到 1..250，最坏 750 个完整矩阵。 */
    static final long DEFAULT_CACHE_MAX_ENTRIES = 32;

    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final long maxResponseBytes;
    private final Duration cacheTtl;
    private final ObjectMapper objectMapper;
    private final Map<String, CacheEntry> successCache;

    /** Spring 构造注入入口；下方 URI/Duration 构造函数供测试传入内存实现。 */
    @Autowired
    public SwCongestionClient(
            @Value("${helix.congestion.sw-congestion.base-url}") String baseUrl,
            @Value("${helix.congestion.sw-congestion.request-timeout-ms:5000}") long requestTimeoutMs,
            @Value("${helix.congestion.sw-congestion.max-response-bytes:8388608}") long maxResponseBytes,
            @Value("${helix.congestion.sw-congestion.cache-ttl-seconds:300}") long cacheTtlSeconds,
            @Value("${helix.congestion.sw-congestion.cache-max-entries:32}") long cacheMaxEntries,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)), Duration.ofMillis(requestTimeoutMs),
                maxResponseBytes, Duration.ofSeconds(cacheTtlSeconds), cacheMaxEntries, objectMapper);
    }

    public SwCongestionClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                               Duration cacheTtl, ObjectMapper objectMapper) {
        this(baseUri, requestTimeout, maxResponseBytes, cacheTtl,
                DEFAULT_CACHE_MAX_ENTRIES, objectMapper);
    }

    public SwCongestionClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                               Duration cacheTtl, long cacheMaxEntries, ObjectMapper objectMapper) {
        this.baseUri = baseUri;
        this.client = HttpClient.newBuilder().connectTimeout(requestTimeout).build();
        this.requestTimeout = requestTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.cacheTtl = cacheTtl;
        this.objectMapper = objectMapper;
        final int boundedSize = (int) Math.max(1, cacheMaxEntries);
        // 按访问顺序淘汰的 LRU。days 是任意 1..250 的整数，若不设上限，最多会有
        // 750 个完整矩阵常驻（每个几十万点位），认证用户逐个试参数即可把堆撑爆。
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
     * 读取拥挤度矩阵。
     *
     * @param level 行业层级：{@code 1} 或 {@code 2}；{@code null} 表示两级都要
     * @param days  最近 N 个交易日；{@code null} 时用服务端默认
     */
    public SwCongestionMatrix fetch(String level, Integer days) {
        String cacheKey = String.valueOf(level) + "|" + String.valueOf(days);
        CacheEntry cached = successCache.get(cacheKey);
        if (cached != null) {
            if (cached.expiresAt().isAfter(java.time.Instant.now())) {
                return cached.matrix();
            }
            // 过期条目主动移除；否则每次请求都会留下一个不再命中的大对象。
            successCache.remove(cacheKey);
        }
        SwCongestionMatrix matrix = doFetch(level, days);
        successCache.put(cacheKey, new CacheEntry(matrix, java.time.Instant.now().plus(cacheTtl)));
        return matrix;
    }

    private SwCongestionMatrix doFetch(String level, Integer days) {
        StringBuilder uri = new StringBuilder(baseUri.toString());
        uri.append("?");
        if (level != null && !level.isBlank()) {
            uri.append("level=").append(encode(level));
            uri.append("&");
        }
        if (days != null && days > 0) {
            uri.append("days=").append(days);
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
            throw new SwCongestionUnavailableException("申万行业拥挤度请求失败: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SwCongestionUnavailableException("申万行业拥挤度请求被中断", exception);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            closeQuietly(response.body());
            throw new SwCongestionUnavailableException(
                    "申万行业拥挤度返回 HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            byte[] payload = readLimited(body, maxResponseBytes);
            JsonNode root = objectMapper.readTree(payload);
            if (!CONTRACT_VERSION.equals(root.path("contractVersion").asText(null))) {
                throw new SwCongestionUnavailableException("申万行业拥挤度契约版本不匹配");
            }
            if (!root.path("success").asBoolean(false)) {
                throw new SwCongestionUnavailableException(
                        "申万行业拥挤度返回错误: " + root.path("code").asText(null));
            }
            return parse(root);
        } catch (SwCongestionUnavailableException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new SwCongestionUnavailableException("申万行业拥挤度响应解析失败", exception);
        }
    }

    /**
     * 边读边限，避免把超大响应整体读进内存后才检查。
     *
     * {@code BodyHandlers.ofString()} 会先完整缓冲响应体，8MB 上限只能拦住
     * “解析之后”的内存峰值；上游异常时仍可能把进程堆打满。
     */
    private static byte[] readLimited(InputStream body, long limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = body.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                throw new SwCongestionUnavailableException("申万行业拥挤度响应超过大小上限");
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

    static SwCongestionMatrix parse(JsonNode root) {
        List<String> dates = new ArrayList<>();
        for (JsonNode node : root.path("dates")) {
            dates.add(node.asText());
        }
        if (dates.isEmpty()) {
            throw new SwCongestionUnavailableException("申万行业拥挤度缺少日期轴");
        }
        Map<String, List<SwCongestionIndustry>> levels = new LinkedHashMap<>();
        JsonNode levelsNode = root.path("levels");
        if (!levelsNode.isObject()) {
            throw new SwCongestionUnavailableException("申万行业拥挤度缺少 levels 字段");
        }
        levelsNode.fields().forEachRemaining(entry -> {
            List<SwCongestionIndustry> industries = new ArrayList<>();
            for (JsonNode node : entry.getValue()) {
                industries.add(SwCongestionIndustry.from(node));
            }
            levels.put(entry.getKey(), industries);
        });
        return new SwCongestionMatrix(
                root.path("coverageStart").asText(null),
                root.path("coverageEnd").asText(null),
                dates,
                levels);
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String trimmed = baseUrl == null ? "" : baseUrl.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("申万行业拥挤度接口地址不能为空");
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record CacheEntry(SwCongestionMatrix matrix, java.time.Instant expiresAt) {
    }
}
