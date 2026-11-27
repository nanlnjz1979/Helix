package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * {@link OutboxEventRepository} 的 JDBC 实现，操作 {@code outbox_events} 表。
 * {@code claimPending} 用 {@code FOR UPDATE SKIP LOCKED} 抢占可投递事件并累加 attempts；
 * markPublished/markProcessed/markRetry/markFailed 均限定 {@code status='pending'}，
 * 保证状态迁移幂等且不被并发覆盖。
 */
@Repository
public class JdbcOutboxEventRepository implements OutboxEventRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcOutboxEventRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public void insert(OutboxEvent event) {
        try {
            jdbc.update("INSERT INTO outbox_events(event_id, aggregate_type, aggregate_id, event_type, payload_json, available_at) "
                            + "VALUES (?, ?, ?, ?, ?::jsonb, ?)",
                    event.eventId(), event.aggregateType(), event.aggregateId(), event.eventType(),
                    objectMapper.writeValueAsString(event.payload()), event.availableAt());
        } catch (JsonProcessingException exception) {
            throw new BacktestValidationException("Outbox 事件无法序列化");
        }
    }

    @Override
    public boolean requeueSubmission(String runId) {
        return jdbc.update(
                "UPDATE outbox_events SET status = 'pending', attempts = 0, "
                        + "available_at = CURRENT_TIMESTAMP, published_at = NULL, last_error = NULL "
                        + "WHERE aggregate_type = 'backtest_run' AND aggregate_id = ? "
                        + "AND event_type = 'BACKTEST_SUBMIT_REQUESTED' "
                        + "AND status IN ('pending', 'published', 'failed')",
                runId) > 0;
    }

    @Override
    public List<OutboxEvent> claimPending(int limit) {
        List<OutboxEvent> events = jdbc.query(
                "SELECT event_id, aggregate_type, aggregate_id, event_type, payload_json, available_at, attempts "
                        + "FROM outbox_events WHERE status = 'pending' AND available_at <= CURRENT_TIMESTAMP "
                        + "ORDER BY created_at, event_id LIMIT ? FOR UPDATE SKIP LOCKED",
                this::mapOne, limit);
        events.forEach(event -> jdbc.update(
                "UPDATE outbox_events SET attempts = attempts + 1 WHERE event_id = ?", event.eventId()));
        return events.stream().map(event -> new OutboxEvent(event.eventId(), event.aggregateType(), event.aggregateId(),
                event.eventType(), event.payload(), event.availableAt(), event.attempts() + 1)).toList();
    }

    @Override
    public void markPublished(String eventId, ExecutionGatewaySubmission submission) {
        jdbc.update("UPDATE outbox_events SET status = 'published', published_at = CURRENT_TIMESTAMP, last_error = NULL "
                        + "WHERE event_id = ? AND status = 'pending'", eventId);
    }

    @Override
    public void markProcessed(String eventId) {
        jdbc.update("UPDATE outbox_events SET status = 'published', published_at = CURRENT_TIMESTAMP, last_error = NULL "
                        + "WHERE event_id = ? AND status = 'pending'", eventId);
    }

    @Override
    public void markRetry(String eventId, String error, int delaySeconds) {
        jdbc.update("UPDATE outbox_events SET available_at = CURRENT_TIMESTAMP + (? * INTERVAL '1 second'), last_error = ? "
                        + "WHERE event_id = ? AND status = 'pending'", delaySeconds, error, eventId);
    }

    @Override
    public void markFailed(String eventId, String error) {
        jdbc.update("UPDATE outbox_events SET status = 'failed', last_error = ? WHERE event_id = ? AND status = 'pending'",
                error, eventId);
    }

    private OutboxEvent mapOne(ResultSet rs, int rowNum) throws SQLException {
        try {
            return new OutboxEvent(rs.getString("event_id"), rs.getString("aggregate_type"),
                    rs.getString("aggregate_id"), rs.getString("event_type"),
                    objectMapper.readValue(rs.getString("payload_json"),
                            new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { }),
                    rs.getObject("available_at", OffsetDateTime.class), rs.getInt("attempts"));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Outbox payload 损坏", exception);
        }
    }
}
