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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * stockdata 单只股票日线序列接口的 HTTP 适配层。
 *
 * <p>与 {@link SwConstituentsClient} 同样的职责划分：超时、响应大小上限、
 * 契约版本校验与 TTL 缓存；复权口径与序列内容全部由 stockdata 计算。</p>
 *
 * <p>缓存键含股票代码与回看天数。抽屉一次只展开一只股票，缓存命中率低，
 * TTL 取短（默认 60 秒）——日线数据一天只变一次，但刚收盘的几分钟会变，
 * 短 TTL 能让用户在盘后立刻看到当日新数据。</p>
 */
@Component
public class SwConstituentDailyClient {
    static final String CONTRACT_VERSION = "1.0.0";
    static final long DEFAULT_CACHE_MAX_ENTRIES = 64;

    private final URI baseUri;
    private final HttpClient client;
    private final Duration requestTimeout;
    private final long maxResponseBytes;
    private final Duration cacheTtl;
    private final ObjectMapper objectMapper;
    private final Map<String, CacheEntry> successCache;

    @Autowired
    public SwConstituentDailyClient(
            @Value("${helix.congestion.sw-constituent-daily.base-url}") String baseUrl,
            @Value("${helix.congestion.sw-constituent-daily.request-timeout-ms:5000}") long requestTimeoutMs,
            @Value("${helix.congestion.sw-constituent-daily.max-response-bytes:4194304}") long maxResponseBytes,
            @Value("${helix.congestion.sw-constituent-daily.cache-ttl-seconds:60}") long cacheTtlSeconds,
            @Value("${helix.congestion.sw-constituent-daily.cache-max-entries:64}") long cacheMaxEntries,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)), Duration.ofMillis(requestTimeoutMs),
                maxResponseBytes, Duration.ofSeconds(cacheTtlSeconds), cacheMaxEntries, objectMapper);
    }

    public SwConstituentDailyClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                                    Duration cacheTtl, ObjectMapper objectMapper) {
        this(baseUri, requestTimeout, maxResponseBytes, cacheTtl,
                DEFAULT_CACHE_MAX_ENTRIES, objectMapper);
    }

    public SwConstituentDailyClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                                    Duration cacheTtl, long cacheMaxEntries, ObjectMapper objectMapper) {
        this.baseUri = baseUri;
        this.client = HttpClient.newBuilder().connectTimeout(requestTimeout).build();
        this.requestTimeout = requestTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.cacheTtl = cacheTtl;
        this.objectMapper = objectMapper;
        final int boundedSize = (int) Math.max(1, cacheMaxEntries);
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
     * 读取单只股票的日线序列。
     *
     * @param code 6 位股票代码
     * @param days 回看交易日数；null 表示用 stockdata 的缺省值
     * @param end  可选截止日（YYYY-MM-DD）；null 表示用当天
     */
    public SwConstituentDaily fetch(String code, Integer days, String end) {
        String cacheKey = code + "|" + (days == null ? "" : days) + "|" + (end == null ? "" : end);
        CacheEntry cached = successCache.get(cacheKey);
        if (cached != null) {
            if (cached.expiresAt().isAfter(Instant.now())) {
                return cached.daily();
            }
            successCache.remove(cacheKey);
        }
        SwConstituentDaily daily = doFetch(code, days, end);
        successCache.put(cacheKey, new CacheEntry(daily, Instant.now().plus(cacheTtl)));
        return daily;
    }

    private SwConstituentDaily doFetch(String code, Integer days, String end) {
        StringBuilder uri = new StringBuilder(baseUri.toString())
                .append("/").append(encode(code)).append("/daily");
        boolean first = true;
        if (days != null && days > 0) {
            uri.append("?days=").append(days);
            first = false;
        }
        if (end != null && !end.isBlank()) {
            uri.append(first ? "?" : "&").append("end=").append(encode(end));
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
                    "股票日线序列请求失败: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SwConstituentsUnavailableException("股票日线序列请求被中断", exception);
        }
        if (response.statusCode() == 404) {
            closeQuietly(response.body());
            throw new SwConstituentsNotFoundException("该股票在所选日期前没有可用行情");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            closeQuietly(response.body());
            throw new SwConstituentsUnavailableException(
                    "股票日线序列返回 HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            byte[] payload = readLimited(body, maxResponseBytes);
            JsonNode root = objectMapper.readTree(payload);
            if (!CONTRACT_VERSION.equals(root.path("contractVersion").asText(null))) {
                throw new SwConstituentsUnavailableException("股票日线序列契约版本不匹配");
            }
            if (!root.path("success").asBoolean(false)) {
                throw new SwConstituentsUnavailableException(
                        "股票日线序列返回错误: " + root.path("code").asText(null));
            }
            return parse(root);
        } catch (SwConstituentsUnavailableException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new SwConstituentsUnavailableException("股票日线序列响应解析失败", exception);
        }
    }

    static SwConstituentDaily parse(JsonNode root) {
        SwConstituentDaily daily = SwConstituentDaily.from(root);
        if (daily.series().isEmpty()) {
            throw new SwConstituentsUnavailableException("股票日线序列为空");
        }
        return daily;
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
                throw new SwConstituentsUnavailableException("股票日线序列响应超过大小上限");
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
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record CacheEntry(SwConstituentDaily daily, Instant expiresAt) {
    }
}
