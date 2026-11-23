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
 * stockdata 板块机会筛选只读接口的 HTTP 适配层。
 *
 * <p>职责：超时、响应体大小上限、契约版本与体结构校验、成功响应 TTL 缓存。
 * 候选规则与分位口径完全由 stockdata 计算，Helix 只透传与校验——
 * 如果在 Java 侧再算一遍「不拥挤 / 相对强度 / 过热」，两处口径必然漂移。</p>
 */
@Component
public class SwCandidatesClient {
    static final String CONTRACT_VERSION = "1.1.0";
    /** 缓存条目上限：阈值是连续值，不设上限时认证用户逐个试参数即可撑大堆。 */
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
    public SwCandidatesClient(
            @Value("${helix.congestion.sw-candidates.base-url}") String baseUrl,
            @Value("${helix.congestion.sw-candidates.request-timeout-ms:15000}") long requestTimeoutMs,
            @Value("${helix.congestion.sw-candidates.max-response-bytes:8388608}") long maxResponseBytes,
            @Value("${helix.congestion.sw-candidates.cache-ttl-seconds:300}") long cacheTtlSeconds,
            @Value("${helix.congestion.sw-candidates.cache-max-entries:32}") long cacheMaxEntries,
            ObjectMapper objectMapper) {
        this(URI.create(normalizeBaseUrl(baseUrl)), Duration.ofMillis(requestTimeoutMs),
                maxResponseBytes, Duration.ofSeconds(cacheTtlSeconds), cacheMaxEntries, objectMapper);
    }

    public SwCandidatesClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                              Duration cacheTtl, ObjectMapper objectMapper) {
        this(baseUri, requestTimeout, maxResponseBytes, cacheTtl,
                DEFAULT_CACHE_MAX_ENTRIES, objectMapper);
    }

    public SwCandidatesClient(URI baseUri, Duration requestTimeout, long maxResponseBytes,
                              Duration cacheTtl, long cacheMaxEntries, ObjectMapper objectMapper) {
        this.baseUri = baseUri;
        this.client = HttpClient.newBuilder().connectTimeout(requestTimeout).build();
        this.requestTimeout = requestTimeout;
        this.maxResponseBytes = maxResponseBytes;
        this.cacheTtl = cacheTtl;
        this.objectMapper = objectMapper;
        final int boundedSize = (int) Math.max(1, cacheMaxEntries);
        // 按访问顺序淘汰的 LRU。一次筛选约 2-5 秒，缓存命中时页面切视图几乎即时。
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
     * 读取候选快照。
     *
     * @param level             行业层级：1 / 2
     * @param date              可选截止日（YYYY-MM-DD）；null 表示 stockdata 取最新交易日
     * @param selfQuantileMax   个股自身换手分位上限
     * @param relStrengthMin    相对板块强度下限（百分点）
     * @param singleDayShareMax 最大单日涨幅占比上限
     * @param enableNotCrowded  是否把「不拥挤」作为分组条件
     * @param enableModerateGain 是否把「涨幅温和」作为分组条件
     * @param enableFundamental 是否把基本面为正作为硬筛
     * @param enableRelStrong   是否把相对强度作为硬筛
     */
    public SwCandidatesSnapshot fetch(String level, String date,
                                      double selfQuantileMax, double relStrengthMin,
                                      double singleDayShareMax,
                                      boolean enableNotCrowded, boolean enableModerateGain,
                                      boolean enableFundamental, boolean enableRelStrong) {
        String cacheKey = String.join("|",
                level, date == null ? "" : date,
                Double.toString(selfQuantileMax), Double.toString(relStrengthMin),
                Double.toString(singleDayShareMax),
                Boolean.toString(enableNotCrowded), Boolean.toString(enableModerateGain),
                Boolean.toString(enableFundamental), Boolean.toString(enableRelStrong));
        CacheEntry cached = successCache.get(cacheKey);
        if (cached != null) {
            if (cached.expiresAt().isAfter(Instant.now())) {
                return cached.snapshot();
            }
            successCache.remove(cacheKey);
        }
        SwCandidatesSnapshot snapshot = doFetch(level, date, selfQuantileMax,
                relStrengthMin, singleDayShareMax, enableNotCrowded, enableModerateGain,
                enableFundamental, enableRelStrong);
        successCache.put(cacheKey, new CacheEntry(snapshot, Instant.now().plus(cacheTtl)));
        return snapshot;
    }

    private SwCandidatesSnapshot doFetch(String level, String date,
                                         double selfQuantileMax, double relStrengthMin,
                                         double singleDayShareMax,
                                         boolean enableNotCrowded, boolean enableModerateGain,
                                         boolean enableFundamental, boolean enableRelStrong) {
        StringBuilder uri = new StringBuilder(baseUri.toString())
                .append("?level=").append(encode(level))
                .append("&selfQuantileMax=").append(selfQuantileMax)
                .append("&relStrengthMin=").append(relStrengthMin)
                .append("&singleDayShareMax=").append(singleDayShareMax)
                .append("&enableNotCrowded=").append(enableNotCrowded)
                .append("&enableModerateGain=").append(enableModerateGain)
                .append("&enableFundamental=").append(enableFundamental)
                .append("&enableRelStrong=").append(enableRelStrong);
        if (date != null && !date.isBlank()) {
            uri.append("&date=").append(encode(date));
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
            throw new SwCongestionUnavailableException(
                    "板块机会筛选请求失败: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SwCongestionUnavailableException("板块机会筛选请求被中断", exception);
        }
        if (response.statusCode() == 404) {
            closeQuietly(response.body());
            throw new SwCandidatesNotFoundException("所选日期没有可用的板块机会数据");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            closeQuietly(response.body());
            throw new SwCongestionUnavailableException(
                    "板块机会筛选返回 HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            byte[] payload = readLimited(body, maxResponseBytes);
            JsonNode root = objectMapper.readTree(payload);
            if (!CONTRACT_VERSION.equals(root.path("contractVersion").asText(null))) {
                throw new SwCongestionUnavailableException("板块机会筛选契约版本不匹配");
            }
            if (!root.path("success").asBoolean(false)) {
                throw new SwCongestionUnavailableException(
                        "板块机会筛选返回错误: " + root.path("code").asText(null));
            }
            return parse(root);
        } catch (SwCongestionUnavailableException | SwCandidatesNotFoundException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new SwCongestionUnavailableException("板块机会筛选响应解析失败", exception);
        }
    }

    static SwCandidatesSnapshot parse(JsonNode root) {
        String asOf = root.path("asOf").asText("");
        if (asOf.isBlank()) {
            throw new SwCongestionUnavailableException("板块机会筛选缺少 asOf 字段");
        }
        JsonNode summaryNode = root.path("summary");
        if (!summaryNode.isObject()) {
            throw new SwCongestionUnavailableException("板块机会筛选缺少 summary 字段");
        }
        JsonNode thresholdsNode = root.path("thresholds");
        if (!thresholdsNode.isObject()) {
            throw new SwCongestionUnavailableException("板块机会筛选缺少 thresholds 字段");
        }
        List<SwCandidateIndustry> industries = new ArrayList<>();
        for (JsonNode node : root.path("industries")) {
            industries.add(SwCandidateIndustry.from(node));
        }
        List<SwCandidateStock> stocks = new ArrayList<>();
        for (JsonNode node : root.path("stocks")) {
            stocks.add(SwCandidateStock.from(node));
        }
        return new SwCandidatesSnapshot(
                asOf, industries, stocks,
                SwCandidateSummary.from(summaryNode),
                SwCandidateThresholds.from(thresholdsNode));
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
                throw new SwCongestionUnavailableException("板块机会筛选响应超过大小上限");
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
            throw new IllegalArgumentException("板块机会筛选接口地址不能为空");
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record CacheEntry(SwCandidatesSnapshot snapshot, Instant expiresAt) {
    }
}
