package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 数据分析仓库：验证 UTC 边界与「状态折叠成日桶」。
 *
 * <p>把状态映射（succeeded/failed/timed_out 各归各位、在途只计入 total）单独钉住——
 * 这是整条链路里最容易写错、又最不容易在页面上看出来的地方。</p>
 *
 * <p>注意：仓库里「只做副作用、不收集行」的查询用的是单参 lambda，绑定到
 * {@link RowCallbackHandler}；只有需要返回值的查询才是 {@link RowMapper}。</p>
 */
class JdbcAdminAnalyticsRepositoryTest {

    @Test
    void foldsRunStatusesIntoUtcDayBucketsAndKeepsInFlightInTotalOnly() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Number.class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        LocalDate day = LocalDate.of(2026, 10, 7);
        List<ResultSet> rows = List.of(
                row(day, "succeeded", 3L),
                row(day, "failed", 1L),
                row(day, "timed_out", 2L),
                row(day, "running", 4L));   // 在途：只进 total，不进任何终态

        // query(String, RowCallbackHandler, Object...) 是 void 方法，只能用 doAnswer 驱动；
        // 真实 JDBC 会对每一行调用一次 handler，这里手工把 4 行都喂进去
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("GROUP BY day, status")) {
                RowCallbackHandler handler = invocation.getArgument(1);
                for (ResultSet rs : rows) {
                    handler.processRow(rs);
                }
            }
            return null;
        }).when(jdbc).query(anyString(), any(RowCallbackHandler.class), any(Object[].class));

        AdminAnalyticsRepository.Aggregates aggregates = new JdbcAdminAnalyticsRepository(jdbc)
                .load(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 10));

        Map<LocalDate, AdminAnalytics.Runs.Day> runDays = aggregates.runDays();
        assertEquals(1, runDays.size());
        AdminAnalytics.Runs.Day bucket = runDays.get(day);
        assertEquals(10L, bucket.total(), "total 应含在途");
        assertEquals(3L, bucket.succeeded());
        assertEquals(1L, bucket.failed());
        assertEquals(2L, bucket.timedOut());
    }

    @Test
    void queriesTheHalfOpenUtcWindowInclusiveOfTheEndDay() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Number.class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        // RowCallbackHandler 那个重载返回 void，mock 默认就是空操作，无需打桩

        new JdbcAdminAnalyticsRepository(jdbc).load(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 10));

        // 上界取次日零点：窗口含 10-10 全天
        OffsetDateTime expectedStart = LocalDate.of(2026, 10, 1).atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime expectedEnd = LocalDate.of(2026, 10, 11).atStartOfDay().atOffset(ZoneOffset.UTC);
        verify(jdbc, atLeastOnce()).query(contains("AT TIME ZONE 'UTC'"),
                any(RowCallbackHandler.class), eq(expectedStart), eq(expectedEnd));
    }

    private static ResultSet row(LocalDate day, String status, long count) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject("day", LocalDate.class)).thenReturn(day);
        when(rs.getString("status")).thenReturn(status);
        when(rs.getLong("count")).thenReturn(count);
        return rs;
    }
}
