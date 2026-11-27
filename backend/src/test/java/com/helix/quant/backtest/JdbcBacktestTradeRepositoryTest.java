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

    @Test
    void castsCursorTradeIdToNumericSoParameterizedComparisonDoesNotFail() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BacktestTrade>>any(), any(Object[].class)))
                .thenReturn(List.of());
        String cursor = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "2024-01-03T00:00Z|77".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        new JdbcBacktestTradeRepository(jdbc).findPage("bt_1", "user-1", cursor, 10, null, null, null);

        // trade_id 列是 varchar：to_number(...) 的结果是 numeric，而 cursor 参数按 text 传入。
        // Postgres 不会在参数上做隐式转换，比较会报 "operator does not exist: numeric < text"，
        // 翻第二页直接 500，个股盈亏图因此整块不显示。这里必须显式把参数转成 numeric。
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), eq("bt_1"), eq("user-1"),
                eq(OffsetDateTime.parse("2024-01-03T00:00Z")), eq("77"), eq(11));
        assertThat(sql.getValue()).contains("to_number(?, '999999999999')");
    }

    @Test
    void ordersSameSecondTradesByNumericSequenceNotLexicographic() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BacktestTrade>>any(), any(Object[].class)))
                .thenReturn(List.of());

        new JdbcBacktestTradeRepository(jdbc).findPage("bt_1", "user-1", null, 10, null, null, null);

        // trade_id 是 Worker 自增的纯数字串：按字典序 '9' > '10'，同一时间内的
        // 第 10 笔会被排到第 9 笔前面，用户看到的时间顺序就乱了。必须按数值排。
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), eq("bt_1"), eq("user-1"), eq(11));
        assertThat(sql.getValue()).contains("to_number(t.trade_id");
    }
}
