package com.helix.quant.congestion;

import org.springframework.stereotype.Service;

/**
 * 申万行业周期状态查询编排。
 *
 * <p>只做参数校验与异常映射，HTTP 细节在 {@link SwCycleClient}，
 * 口径计算在 stockdata 侧。</p>
 */
@Service
public class SwCycleService {
    /** 允许的行业层级。 */
    private static final String LEVEL_FIRST = "1";
    private static final String LEVEL_SECOND = "2";
    /** 单次查询的最大交易日数，与 stockdata 侧的上限一致。 */
    static final int MAX_DAYS = 250;
    static final int DEFAULT_DAYS = 30;

    private final SwCycleClient client;

    public SwCycleService(SwCycleClient client) {
        this.client = client;
    }

    public SwCycleSnapshot query(String level, Integer days) {
        String normalizedLevel = normalizeLevel(level);
        int normalizedDays = normalizeDays(days);
        return client.fetch(normalizedLevel, normalizedDays);
    }

    static String normalizeLevel(String level) {
        if (level == null || level.isBlank() || "all".equals(level)) {
            return LEVEL_SECOND;
        }
        String trimmed = level.trim();
        if (!LEVEL_FIRST.equals(trimmed) && !LEVEL_SECOND.equals(trimmed)) {
            throw new IllegalArgumentException("level 只能是 1 或 2");
        }
        return trimmed;
    }

    static int normalizeDays(Integer days) {
        if (days == null) {
            return DEFAULT_DAYS;
        }
        if (days < 1) {
            throw new IllegalArgumentException("days 必须大于 0");
        }
        return Math.min(days, MAX_DAYS);
    }
}

