package com.helix.quant.congestion;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 申万行业成分股查询编排。
 *
 * <p>只做参数校验；HTTP、缓存与契约校验在 {@link SwConstituentsClient}，
 * 指标口径在 stockdata。</p>
 */
@Service
public class SwConstituentsService {
    private static final String LEVEL_FIRST = "1";
    private static final String LEVEL_SECOND = "2";
    private static final int MAX_INDUSTRY_LENGTH = 40;

    private final SwConstituentsClient client;

    public SwConstituentsService(SwConstituentsClient client) {
        this.client = client;
    }

    public SwConstituentsSnapshot query(String level, String industry, String end) {
        String normalizedLevel = normalizeLevel(level);
        String normalizedIndustry = normalizeIndustry(industry);
        String normalizedEnd = normalizeEnd(end);
        return client.fetch(normalizedLevel, normalizedIndustry, normalizedEnd);
    }

    static String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            throw new IllegalArgumentException("level 不能为空");
        }
        String trimmed = level.trim();
        if (!LEVEL_FIRST.equals(trimmed) && !LEVEL_SECOND.equals(trimmed)) {
            throw new IllegalArgumentException("level 只能是 1 或 2");
        }
        return trimmed;
    }

    static String normalizeIndustry(String industry) {
        if (industry == null || industry.isBlank()) {
            throw new IllegalArgumentException("industry 不能为空");
        }
        String trimmed = industry.trim();
        if (trimmed.length() > MAX_INDUSTRY_LENGTH) {
            throw new IllegalArgumentException("industry 长度不能超过 " + MAX_INDUSTRY_LENGTH);
        }
        return trimmed;
    }

    static String normalizeEnd(String end) {
        if (end == null || end.isBlank()) {
            return null;
        }
        String trimmed = end.trim();
        try {
            LocalDate.parse(trimmed);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("end 必须是 YYYY-MM-DD");
        }
        return trimmed;
    }
}
