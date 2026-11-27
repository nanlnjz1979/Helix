package com.helix.quant.strategy;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcStrategyRepositoryTest {
    @Test
    void softDeletesOnlyTheOwnedLiveStrategyAndAuditsTheAction() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(ArgumentMatchers.contains("UPDATE strategies"), ArgumentMatchers.any(Object[].class)))
                .thenReturn(1);

        new JdbcStrategyRepository(jdbc, new com.fasterxml.jackson.databind.ObjectMapper())
                .softDelete("usr_1", "st_1");

        verify(jdbc).update(ArgumentMatchers.contains("deleted_at = COALESCE"),
                ArgumentMatchers.eq("st_1"), ArgumentMatchers.eq("usr_1"));
        verify(jdbc).update(ArgumentMatchers.contains("INSERT INTO audit_logs"),
                ArgumentMatchers.any(Object[].class));
    }

    @Test
    void treatsAnAlreadyDeletedOwnedStrategyAsIdempotent() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(ArgumentMatchers.contains("UPDATE strategies"), ArgumentMatchers.any(Object[].class)))
                .thenReturn(0);
        when(jdbc.queryForObject(ArgumentMatchers.contains("deleted_at IS NOT NULL"),
                ArgumentMatchers.eq(Integer.class), ArgumentMatchers.eq("st_1"), ArgumentMatchers.eq("usr_1")))
                .thenReturn(1);

        new JdbcStrategyRepository(jdbc, new com.fasterxml.jackson.databind.ObjectMapper())
                .softDelete("usr_1", "st_1");

        verify(jdbc, org.mockito.Mockito.never()).update(ArgumentMatchers.contains("INSERT INTO audit_logs"),
                ArgumentMatchers.any(Object[].class));
    }

    @Test
    void returnsTheRunSnapshotAlongsideMetricsFromTheLatestPersistedSuccessfulResult() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("st_1");
        when(row.getString("name")).thenReturn("均线策略");
        when(row.getString("description")).thenReturn("趋势策略");
        when(row.getString("status")).thenReturn("active");
        when(row.getString("current_version_id")).thenReturn("sv_1");
        when(row.getString("strategy_type")).thenReturn("movingAverage");
        when(row.getDouble("last_total_return")).thenReturn(0.2);
        when(row.getDouble("last_max_drawdown")).thenReturn(-0.1);
        when(row.getDouble("last_annualized_return")).thenReturn(0.15);
        when(row.getString("last_successful_run_id")).thenReturn("bt_latest");
        when(row.getObject("last_backtest_start_date", java.time.LocalDate.class))
                .thenReturn(java.time.LocalDate.parse("2022-01-01"));
        when(row.getObject("last_backtest_end_date", java.time.LocalDate.class))
                .thenReturn(java.time.LocalDate.parse("2026-11-03"));
        when(row.getString("last_backtest_dataset_version")).thenReturn("2026-11-02");
        when(row.getInt("last_backtest_strategy_version_no")).thenReturn(3);
        when(row.wasNull()).thenReturn(false);
        when(row.getObject("updated_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-10-01T09:00:00Z"));
        when(row.getObject("last_backtest_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-10-01T08:00:00Z"));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<StrategySummary>>any(), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<StrategySummary> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });

        StrategySummary strategy = new JdbcStrategyRepository(jdbc, new com.fasterxml.jackson.databind.ObjectMapper())
                .findByOwner("usr_1", 50).items().get(0);

        assertThat(strategy.lastSuccessfulRunId()).isEqualTo("bt_latest");
        assertThat(strategy.lastTotalReturn()).isEqualTo(0.2);
        assertThat(strategy.lastBacktestStartDate()).isEqualTo(java.time.LocalDate.parse("2022-01-01"));
        assertThat(strategy.lastBacktestEndDate()).isEqualTo(java.time.LocalDate.parse("2026-11-03"));
        assertThat(strategy.lastBacktestDatasetVersion()).isEqualTo("2026-11-02");
        assertThat(strategy.lastBacktestStrategyVersionNo()).isEqualTo(3);
        verify(jdbc).query(ArgumentMatchers.contains("latest.last_successful_run_id"),
                ArgumentMatchers.<RowMapper<StrategySummary>>any(), any(Object[].class));
        verify(jdbc).query(ArgumentMatchers.contains("'{dateRange,start}'"),
                ArgumentMatchers.<RowMapper<StrategySummary>>any(), any(Object[].class));
        verify(jdbc).query(ArgumentMatchers.contains("'{dataset,version}'"),
                ArgumentMatchers.<RowMapper<StrategySummary>>any(), any(Object[].class));
        verify(jdbc).query(ArgumentMatchers.contains("'strategyVersionNo'"),
                ArgumentMatchers.<RowMapper<StrategySummary>>any(), any(Object[].class));
    }
}
