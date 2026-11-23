package com.helix.quant.congestion;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 板块机会筛选查询编排。
 *
 * <p>只做参数校验；HTTP、缓存与契约校验在 {@link SwCandidatesClient}，
 * 规则与分位口径在 stockdata。</p>
 */
@Service
public class SwCandidatesService {
    private static final String LEVEL_FIRST = "1";
    private static final String LEVEL_SECOND = "2";

    static final double DEFAULT_SELF_QUANTILE_MAX = 70.0;
    static final double DEFAULT_REL_STRENGTH_MIN = 15.0;
    static final double DEFAULT_SINGLE_DAY_SHARE_MAX = 0.40;

    static final boolean DEFAULT_ENABLE_NOT_CROWDED = true;
    static final boolean DEFAULT_ENABLE_MODERATE_GAIN = true;
    static final boolean DEFAULT_ENABLE_FUNDAMENTAL = false;
    static final boolean DEFAULT_ENABLE_REL_STRONG = false;

    private final SwCandidatesClient client;

    public SwCandidatesService(SwCandidatesClient client) {
        this.client = client;
    }

    public SwCandidatesSnapshot query(
            String level,
            String date,
            Double selfQuantileMax,
            Double relStrengthMin,
            Double singleDayShareMax,
            Boolean enableNotCrowded,
            Boolean enableModerateGain,
            Boolean enableFundamental,
            Boolean enableRelStrong) {
        return client.fetch(
                normalizeLevel(level),
                normalizeDate(date),
                bounded(selfQuantileMax, DEFAULT_SELF_QUANTILE_MAX, 0.0, 100.0,
                        "selfQuantileMax"),
                bounded(relStrengthMin, DEFAULT_REL_STRENGTH_MIN, -100.0, 100.0,
                        "relStrengthMin"),
                bounded(singleDayShareMax, DEFAULT_SINGLE_DAY_SHARE_MAX, 0.0, 1.0,
                        "singleDayShareMax"),
                bool(enableNotCrowded, DEFAULT_ENABLE_NOT_CROWDED),
                bool(enableModerateGain, DEFAULT_ENABLE_MODERATE_GAIN),
                bool(enableFundamental, DEFAULT_ENABLE_FUNDAMENTAL),
                bool(enableRelStrong, DEFAULT_ENABLE_REL_STRONG));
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

    static String normalizeDate(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        String trimmed = date.trim();
        try {
            LocalDate.parse(trimmed);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("date 必须是 YYYY-MM-DD");
        }
        return trimmed;
    }

    static double bounded(Double value, double defaultValue,
                          double minimum, double maximum, String name) {
        if (value == null) {
            return defaultValue;
        }
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(
                    name + " 必须在 " + minimum + " 与 " + maximum + " 之间");
        }
        return value;
    }

    static boolean bool(Boolean value, boolean defaultValue) {
        return value == null ? defaultValue : value;
    }
}
