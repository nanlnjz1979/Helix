package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcAdminOverviewRepositoryTest {
    @Test
    void mapsAggregateRowsWithoutExposingRawOperationalData() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM backtest_runs", Number.class)).thenReturn(42L);
        when(jdbc.queryForObject(anyString(), eq(Number.class), any(Object[].class)))
                .thenReturn(0L);

        JdbcAdminOverviewRepository repository = new JdbcAdminOverviewRepository(jdbc);
        AdminOverviewRepository.Aggregates aggregates = repository.load(OffsetDateTime.parse("2026-08-14T07:00:00Z"));

        assertEquals(42L, aggregates.totalRuns());
        assertEquals(0L, aggregates.queueWaiting());
        assertEquals(Map.of(), aggregates.statusCounts());

        verify(jdbc).queryForObject("SELECT COUNT(*) FROM backtest_runs", Number.class);
        verify(jdbc).queryForObject("SELECT COUNT(*) FROM backtest_runs WHERE status IN ('created','submitting','queued')", Number.class);
        verify(jdbc).queryForObject("SELECT COUNT(*) FROM outbox_events WHERE status = 'pending'", Number.class);
        verify(jdbc).queryForObject("SELECT COUNT(*) FROM outbox_events WHERE status = 'failed'", Number.class);
        verify(jdbc).queryForObject(contains("s.run_id IS NULL"), eq(Number.class));
        verify(jdbc).queryForObject(contains("COALESCE(warnings_json, '{}'::jsonb) <> '{}'::jsonb"),
                eq(Number.class), any(Object[].class));
    }

    @Test
    void treatsNullMinimumPendingTimestampAsNoPendingEvent() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM backtest_runs", Number.class)).thenReturn(0L);
        doReturn(Collections.singletonList(null))
                .when(jdbc).query(contains("MIN(created_at)"), any(RowMapper.class));

        AdminOverviewRepository.Aggregates aggregates = new JdbcAdminOverviewRepository(jdbc)
                .load(OffsetDateTime.parse("2026-08-14T07:00:00Z"));

        org.junit.jupiter.api.Assertions.assertNull(aggregates.oldestPendingAt());
    }
}
