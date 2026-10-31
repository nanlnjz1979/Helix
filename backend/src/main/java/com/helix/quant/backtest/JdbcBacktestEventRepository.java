package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.type.TypeReference;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link BacktestEventRepository} 的 JDBC 实现，操作 {@code backtest_events} 表。
 * {@code insertIfAbsent} 以 (run_id, sequence_no) 幂等；{@code upsertSubmissionLog} 写入固定
 * sequence_no=0 的提交日志行，以 event_id 守卫的 ON CONFLICT 覆盖更新，保证同一 run 仅一条提交日志。
 */
@Repository
public class JdbcBacktestEventRepository implements BacktestEventRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcBacktestEventRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean insertIfAbsent(BacktestEvent event) {
        try {
            jdbc.update("INSERT INTO backtest_events(event_id, run_id, celery_task_id, sequence_no, occurred_at, event_type, payload_json, payload_sha256) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)",
                    event.eventId(), event.runId(), event.celeryTaskId(), event.sequence(), event.occurredAt(), event.type(),
                    objectMapper.writeValueAsString(event.payload()), event.payloadSha256());
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        } catch (JsonProcessingException exception) {
            throw new BacktestValidationException("回测事件无法序列化");
        }
    }

    @Override
    public void upsertSubmissionLog(String runId, String level, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("level", level);
        payload.put("stage", "submitting");
        payload.put("message", message);
        try {
            String json = objectMapper.writeValueAsString(payload);
            String checksum = BacktestEventPayloadChecksum.sha256(objectMapper, payload);
            jdbc.update("INSERT INTO backtest_events(event_id, run_id, celery_task_id, sequence_no, occurred_at, event_type, payload_json, payload_sha256) "
                            + "VALUES (?, ?, NULL, 0, CURRENT_TIMESTAMP, 'log', ?::jsonb, ?) "
                            + "ON CONFLICT (run_id, sequence_no) DO UPDATE SET occurred_at = CURRENT_TIMESTAMP, event_type = 'log', "
                            + "payload_json = EXCLUDED.payload_json, payload_sha256 = EXCLUDED.payload_sha256 "
                            + "WHERE backtest_events.event_id = EXCLUDED.event_id",
                    "sublog_" + runId, runId, json, checksum);
        } catch (JsonProcessingException exception) {
            throw new BacktestValidationException("回测事件无法序列化");
        }
    }

    @Override
    public List<BacktestEvent> findAfterSequence(String runId, long sequence) {
        return jdbc.query("SELECT event_id, run_id, celery_task_id, sequence_no, occurred_at, event_type, payload_json, payload_sha256 "
                        + "FROM backtest_events WHERE run_id = ? AND sequence_no > ? ORDER BY sequence_no ASC",
                this::mapEvent, runId, sequence);
    }

    @Override
    public long nextSequence(String runId) {
        Long value = jdbc.queryForObject(
                "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM backtest_events WHERE run_id = ?",
                Long.class, runId);
        return value == null ? 1L : value;
    }

    private BacktestEvent mapEvent(ResultSet rs, int rowNum) throws SQLException {
        try {
            return new BacktestEvent(rs.getString("event_id"), rs.getString("run_id"), rs.getString("celery_task_id"), rs.getLong("sequence_no"),
                    rs.getObject("occurred_at", OffsetDateTime.class), rs.getString("event_type"),
                    objectMapper.readValue(rs.getString("payload_json"), new TypeReference<Map<String, Object>>() { }),
                    rs.getString("payload_sha256"));
        } catch (JsonProcessingException e) {
            throw new SQLException("事件 payload JSON 损坏", e);
        }
    }
}
