package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@link BacktestLogRepository} 的 JDBC 实现：从 {@code backtest_events} 中筛出日志类事件
 * （{@code event_type in ('log','error')}），按 sequence_no 游标分页。level 归一化到
 * trace/debug/info/warning/error（warn→warning，非法值回落 info）。
 */
@Repository
public class JdbcBacktestLogRepository implements BacktestLogRepository {
    private static final Set<String> LOG_LEVELS = Set.of("trace", "debug", "info", "warning", "warn", "error");
    private static final String LOG_FILTER = "event_type IN ('log', 'error')";

    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcBacktestLogRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public BacktestLogPage findPage(String runId, String cursor, int limit) {
        long afterSequence = parseCursor(cursor);
        List<BacktestLogEntry> rows = jdbc.query(
                "SELECT sequence_no, occurred_at, event_type, payload_json "
                        + "FROM backtest_events WHERE run_id = ? AND " + LOG_FILTER
                        + " AND sequence_no > ? ORDER BY sequence_no ASC LIMIT ?",
                (RowMapper<BacktestLogEntry>) this::mapLog,
                runId, afterSequence, limit + 1);
        boolean hasNext = rows.size() > limit;
        List<BacktestLogEntry> items = new ArrayList<>(rows.subList(0, Math.min(limit, rows.size())));
        String nextCursor = hasNext && !items.isEmpty()
                ? Long.toString(items.get(items.size() - 1).sequence()) : null;
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM backtest_events WHERE run_id = ? AND " + LOG_FILTER,
                Long.class, runId);
        return new BacktestLogPage(items, new com.helix.quant.strategy.PageInfo(
                nextCursor, hasNext, limit, total == null ? 0 : total));
    }

    private long parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return -1;
        try {
            long value = Long.parseLong(cursor);
            if (value < 0) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException exception) {
            throw new BacktestValidationException("cursor 不合法");
        }
    }

    private BacktestLogEntry mapLog(ResultSet rs, int rowNum) throws SQLException {
        String eventType = rs.getString("event_type");
        Map<String, Object> payload = readPayload(rs.getString("payload_json"));
        String level = stringValue(payload.get("level"), "info").toLowerCase(Locale.ROOT);
        if (!LOG_LEVELS.contains(level)) level = "info";
        if ("warn".equals(level)) level = "warning";
        String stage = stringValue(payload.get("stage"), "--");
        String message = stringValue(payload.get("message"), eventType);
        return new BacktestLogEntry(rs.getLong("sequence_no"),
                rs.getObject("occurred_at", OffsetDateTime.class), level, stage, message);
    }

    private Map<String, Object> readPayload(String payloadJson) throws SQLException {
        if (payloadJson == null || payloadJson.isBlank()) return Map.of();
        try {
            Map<String, Object> payload = objectMapper.readValue(payloadJson,
                    new TypeReference<Map<String, Object>>() { });
            return payload == null ? Map.of() : payload;
        } catch (JsonProcessingException exception) {
            throw new SQLException("日志 payload JSON 损坏", exception);
        }
    }

    private String stringValue(Object value, String fallback) {
        if (value == null) return fallback;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }
}
