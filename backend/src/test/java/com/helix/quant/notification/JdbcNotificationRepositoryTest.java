package com.helix.quant.notification;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcNotificationRepositoryTest {
    @Test
    void selectsPersistedPayloadForReadableNotificationDetails() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(java.util.List.of());
        JdbcNotificationRepository repository = new JdbcNotificationRepository(
                jdbc, new com.fasterxml.jackson.databind.ObjectMapper());

        repository.findPage("usr_1", null, 25);

        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue()).contains("event_type", "payload", "created_at", "read_state");
    }

    @Test
    void returnsOnlyWhitelistedFieldsForKnownEvents() throws Exception {
        AtomicReference<RowMapper<NotificationItem>> rowMapper = new AtomicReference<>();
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            rowMapper.set(invocation.getArgument(1));
            return java.util.List.of();
        });
        JdbcNotificationRepository repository = new JdbcNotificationRepository(
                jdbc, new com.fasterxml.jackson.databind.ObjectMapper());
        repository.findPage("usr_1", null, 25);

        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("ntf_1");
        when(row.getString("event_type")).thenReturn("SIMULATOR_ADVANCE_SUCCEEDED");
        when(row.getString("payload")).thenReturn("""
                {"tradeDate":"2026-08-15","valuationComplete":true,"totalValue":"1250000","sessionId":"private"}
                """);
        when(row.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-15T10:00:00Z"));
        when(row.getBoolean("read_state")).thenReturn(false);

        NotificationItem item = rowMapper.get().mapRow(row, 0);

        assertThat(item.details()).isEqualTo(Map.of(
                "tradeDate", "2026-08-15",
                "valuationComplete", true,
                "totalValue", "1250000"));
        assertThat(item.details()).doesNotContainKey("sessionId");
    }

    @Test
    void doesNotExposePayloadForUnknownEvents() throws Exception {
        AtomicReference<RowMapper<NotificationItem>> rowMapper = new AtomicReference<>();
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            rowMapper.set(invocation.getArgument(1));
            return java.util.List.of();
        });
        JdbcNotificationRepository repository = new JdbcNotificationRepository(
                jdbc, new com.fasterxml.jackson.databind.ObjectMapper());
        repository.findPage("usr_1", null, 25);

        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("ntf_1");
        when(row.getString("event_type")).thenReturn("FUTURE_INTERNAL_EVENT");
        when(row.getString("payload")).thenReturn("{\"secret\":\"private\"}");
        when(row.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-15T10:00:00Z"));
        when(row.getBoolean("read_state")).thenReturn(false);

        NotificationItem item = rowMapper.get().mapRow(row, 0);

        assertThat(item.details()).isEmpty();
    }

    @Test
    void replacesUnknownCatchUpStopReasonWithSafeValue() throws Exception {
        AtomicReference<RowMapper<NotificationItem>> rowMapper = new AtomicReference<>();
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            rowMapper.set(invocation.getArgument(1));
            return java.util.List.of();
        });
        JdbcNotificationRepository repository = new JdbcNotificationRepository(
                jdbc, new com.fasterxml.jackson.databind.ObjectMapper());
        repository.findPage("usr_1", null, 25);

        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("ntf_1");
        when(row.getString("event_type")).thenReturn("SIMULATOR_CATCH_UP_FINISHED");
        when(row.getString("payload")).thenReturn("""
                {"completedDays":1,"stopReason":"PRIVATE_GATEWAY_ERROR","sessionId":"private"}
                """);
        when(row.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-15T10:00:00Z"));
        when(row.getBoolean("read_state")).thenReturn(false);

        NotificationItem item = rowMapper.get().mapRow(row, 0);

        assertThat(item.details()).containsEntry("stopReason", "UNKNOWN");
        assertThat(item.details()).doesNotContainValue("PRIVATE_GATEWAY_ERROR");
        assertThat(item.details()).doesNotContainKey("sessionId");
    }
}
