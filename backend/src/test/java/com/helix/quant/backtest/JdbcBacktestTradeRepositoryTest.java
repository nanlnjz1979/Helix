package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcBacktestTradeRepositoryTest {
    @Test
    void limitsTradesToTheShanghaiCalendarDay() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BacktestTrade>>any(), any(Object[].class)))
                .thenReturn(List.of());
        LocalDate date = LocalDate.of(2024, 1, 3);
        OffsetDateTime start = date.atStartOfDay().atOffset(ZoneOffset.ofHours(8));
        OffsetDateTime end = date.plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(8));

        new JdbcBacktestTradeRepository(jdbc).findPage("bt_1", "user-1", null, 10, null, null, date);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), eq("bt_1"), eq("user-1"), eq(start), eq(end), eq(11));
        assertThat(sql.getValue()).contains("t.executed_at >= ?").contains("t.executed_at < ?");
    }
}
