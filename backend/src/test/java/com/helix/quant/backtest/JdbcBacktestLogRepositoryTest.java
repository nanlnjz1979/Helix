package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JdbcBacktestLogRepositoryTest {
    @Test
    void mapsLogRowsAndUsesExtraRowToSetHasNext() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        ResultSet first = row(2, "2026-08-15T10:00:00Z", "log", "{\"level\":\"INFO\",\"stage\":\"load\",\"message\":\"loaded\"}");
        ResultSet second = row(3, "2026-08-15T10:00:01Z", "error", "{\"level\":\"WARN\",\"stage\":\"execute\",\"message\":\"failed\"}");
        ResultSet lookahead = row(4, "2026-08-15T10:00:02Z", "log", "{}");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BacktestLogEntry>>any(), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<BacktestLogEntry> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(first, 0), mapper.mapRow(second, 1), mapper.mapRow(lookahead, 2));
                });
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Long.class), eq("bt_1"))).thenReturn(3L);

        BacktestLogPage page = new JdbcBacktestLogRepository(jdbc, objectMapper).findPage("bt_1", "1", 2);

        assertThat(page.items()).extracting(BacktestLogEntry::sequence).containsExactly(2L, 3L);
        assertThat(page.items().get(0)).isEqualTo(new BacktestLogEntry(2,
                OffsetDateTime.of(2026, 8, 15, 10, 0, 0, 0, ZoneOffset.UTC), "info", "load", "loaded"));
        assertThat(page.items().get(1).level()).isEqualTo("warning");
        assertThat(page.items().get(1).stage()).isEqualTo("execute");
        assertThat(page.items().get(1).message()).isEqualTo("failed");
        assertThat(page.page().nextCursor()).isEqualTo("3");
        assertThat(page.page().hasNext()).isTrue();
        assertThat(page.page().pageSize()).isEqualTo(2);
        assertThat(page.page().total()).isEqualTo(3);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), eq("bt_1"), eq(1L), eq(3));
        assertThat(sql.getValue()).contains("event_type IN ('log', 'error')")
                .contains("sequence_no > ?")
                .contains("ORDER BY sequence_no ASC");
    }

    private ResultSet row(long sequence, String occurredAt, String type, String payload) throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getLong("sequence_no")).thenReturn(sequence);
        when(resultSet.getObject("occurred_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse(occurredAt));
        when(resultSet.getString("event_type")).thenReturn(type);
        when(resultSet.getString("payload_json")).thenReturn(payload);
        return resultSet;
    }
}
