package com.helix.quant.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.strategy.PageInfo;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Repository
public class JdbcNotificationRepository implements NotificationRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcNotificationRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public NotificationPage findPage(String userId, String cursor, int pageSize) {
        Cursor decoded = cursor == null ? null : Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder(
                "SELECT id, event_type, created_at, (read_at IS NOT NULL) AS read_state "
                        + "FROM notifications WHERE user_id = ?");
        List<Object> args = new ArrayList<>(List.of(userId));
        if (decoded != null) {
            sql.append(" AND (created_at, id) < (?, ?)");
            args.add(decoded.createdAt());
            args.add(decoded.id());
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        args.add(pageSize + 1);

        List<NotificationItem> rows = jdbc.query(sql.toString(), this::mapOne, args.toArray());
        boolean hasNext = rows.size() > pageSize;
        List<NotificationItem> items = hasNext ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasNext ? Cursor.encode(items.get(items.size() - 1)) : null;
        return new NotificationPage(items, new PageInfo(nextCursor, hasNext, pageSize, items.size()));
    }

    @Override
    public boolean markRead(String userId, String notificationId) {
        int updated = jdbc.update(
                "UPDATE notifications SET read_at = CURRENT_TIMESTAMP "
                        + "WHERE user_id = ? AND id = ? AND read_at IS NULL",
                userId, notificationId);
        if (updated > 0) return true;
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM notifications WHERE user_id = ? AND id = ?)",
                Boolean.class, userId, notificationId);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public void insert(String id, String userId, String eventType, Map<String, Object> payload) {
        try {
            jdbc.update("""
                    INSERT INTO notifications (id, user_id, event_type, payload)
                    VALUES (?, ?, ?, ?::jsonb)
                    ON CONFLICT (id) DO NOTHING
                    """, id, userId, eventType,
                    objectMapper.writeValueAsString(payload == null ? Map.of() : payload));
        } catch (JsonProcessingException exception) {
            throw new NotificationValidationException("通知 payload 无法序列化");
        }
    }

    private NotificationItem mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new NotificationItem(
                rs.getString("id"),
                rs.getString("event_type"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getBoolean("read_state"));
    }

    private record Cursor(OffsetDateTime createdAt, String id) {
        static String encode(NotificationItem item) {
            String value = item.createdAt() + "|" + item.id();
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(value.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                int split = decoded.indexOf('|');
                if (split <= 0 || split == decoded.length() - 1) throw new IllegalArgumentException();
                return new Cursor(OffsetDateTime.parse(decoded.substring(0, split)), decoded.substring(split + 1));
            } catch (RuntimeException exception) {
                throw new NotificationValidationException("通知分页 cursor 不合法");
            }
        }
    }
}
