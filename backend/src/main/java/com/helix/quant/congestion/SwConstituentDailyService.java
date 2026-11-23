package com.helix.quant.congestion;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 单只股票日线序列查询编排。
 *
 * <p>只做参数校验；HTTP、缓存与契约校验在 {@link SwConstituentDailyClient}，
 * 复权口径与序列内容在 stockdata。</p>
 */
@Service
public class SwConstituentDailyService {
    private static final int MAX_DAYS = 250;
    private static final int CODE_LENGTH = 6;

    private final SwConstituentDailyClient client;

    public SwConstituentDailyService(SwConstituentDailyClient client) {
        this.client = client;
    }

    public SwConstituentDaily query(String code, Integer days, String end) {
        String normalizedCode = normalizeCode(code);
        Integer normalizedDays = normalizeDays(days);
        String normalizedEnd = normalizeEnd(end);
        return client.fetch(normalizedCode, normalizedDays, normalizedEnd);
    }

    static String normalizeCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code 不能为空");
        }
        String trimmed = code.trim();
        // 路径参数已经过路由匹配，这里只挡非数字，避免把任意字符串转发给 stockdata。
        if (!trimmed.chars().allMatch(Character::isDigit) || trimmed.length() != CODE_LENGTH) {
            throw new IllegalArgumentException("code 必须是 6 位数字股票代码");
        }
        return trimmed;
    }

    static Integer normalizeDays(Integer days) {
        if (days == null) {
            return null;
        }
        if (days < 1) {
            throw new IllegalArgumentException("days 必须大于 0");
        }
        return Math.min(days, MAX_DAYS);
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
