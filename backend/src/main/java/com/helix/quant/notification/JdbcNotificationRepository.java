package com.helix.quant.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 通知仓储的 JDBC 实现。
 *
 * <p><b>越权防护：</b>所有查询/更新都带 {@code user_id} 条件，用户只能访问自己的通知。
 * <b>字段白名单：</b>通知 payload 可能含内部信息，仅按事件类型暴露
 * {@link #READABLE_DETAIL_FIELDS} 声明的字段，且只放行标量值（见 {@link #readableDetails}）。</p>
 */
@Repository
public class JdbcNotificationRepository implements NotificationRepository {
    // 追平（catch-up）结束事件里可对外暴露的 stopReason 取值；其余一律归为 UNKNOWN。
    private static final Set<String> READABLE_CATCH_UP_STOP_REASONS = Set.of(
            "COMPLETED", "CAUGHT_UP", "MAX_DAYS_REACHED", "NO_NEXT_TRADE_DATE", "ADVANCE_FAILED",
            "SESSION_PAUSED", "SESSION_STOPPED");
    // 各事件类型允许暴露给前端的明细字段白名单（其余字段不下发）。
    private static final Map<String, Set<String>> READABLE_DETAIL_FIELDS = Map.of(
            "SIMULATOR_ADVANCE_SUCCEEDED", Set.of("tradeDate", "valuationComplete", "totalValue"),
            "SIMULATOR_ADVANCE_FAILED", Set.of("tradeDate"),
            "SIMULATOR_CATCH_UP_FINISHED", Set.of("completedDays", "stopReason"),
            "SIMULATOR_RISK_MAX_DRAWDOWN_BREACH", Set.of("message", "severity"),
            "SIMULATOR_RISK_MAX_POSITION_WEIGHT", Set.of("message", "severity"));

    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcNotificationRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    // 游标分页：多取一条（pageSize+1）判断是否还有下一页，按 (created_at, id) 严格降序保证游标稳定。
    @Override
    public NotificationPage findPage(String userId, String cursor, int pageSize) {
        Cursor decoded = cursor == null ? null : Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder(
                "SELECT id, event_type, payload, created_at, (read_at IS NOT NULL) AS read_state "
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

    // 幂等标记：仅当当前未读时才更新；若未更新则回查是否存在，以区分「已读」与「不存在」。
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

    // 插入通知；payload 序列化为 jsonb，按 id 幂等（重复插入静默忽略）。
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

    // 行 → 视图：payload 经白名单过滤后作为 details 暴露。
    private NotificationItem mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new NotificationItem(
                rs.getString("id"),
                rs.getString("event_type"),
                readableDetails(rs.getString("event_type"), rs.getString("payload")),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getBoolean("read_state"));
    }

    // 仅暴露事件类型白名单内的标量字段；stopReason 额外收敛到已知取值集合，未知归为 UNKNOWN。
    // payload 解析失败或类型不在白名单时返回空 Map，绝不透传原始 payload。
    private Map<String, Object> readableDetails(String eventType, String payloadJson) {
        Set<String> allowedFields = READABLE_DETAIL_FIELDS.get(eventType);
        if (allowedFields == null || payloadJson == null || payloadJson.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(
                    payloadJson, new TypeReference<>() { });
            Map<String, Object> details = new LinkedHashMap<>();
            for (String field : allowedFields) {
                Object value = payload.get(field);
                if ("SIMULATOR_CATCH_UP_FINISHED".equals(eventType) && "stopReason".equals(field)) {
                    if (value instanceof String reason) {
                        details.put(field, READABLE_CATCH_UP_STOP_REASONS.contains(reason) ? reason : "UNKNOWN");
                    }
                    continue;
                }
                if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                    details.put(field, value);
                }
            }
            return Map.copyOf(details);
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    // 游标：把「最后一条的 (createdAt, id)」Base64(URL-safe, 无填充) 编码；解码失败即视为非法游标。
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
