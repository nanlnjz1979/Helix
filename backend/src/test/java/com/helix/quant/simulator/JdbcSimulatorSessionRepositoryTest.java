package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcSimulatorSessionRepositoryTest {
    @Test
    void locksSessionRowWhenPreparingCatchUpAdvance() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<SimulatorSessionRecord>>any(), any(Object[].class)))
                .thenReturn(List.of());

        new JdbcSimulatorSessionRepository(jdbc, new ObjectMapper()).findByIdForUpdate("sims_1");

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), ArgumentMatchers.<RowMapper<SimulatorSessionRecord>>any(), any(Object[].class));
        assertThat(sql.getValue()).contains("WHERE id = ? FOR UPDATE");
    }

    @Test
    void insertsFrozenStrategyMetadata() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcSimulatorSessionRepository(jdbc, new ObjectMapper()).insert(session());

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        var values = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(), values.capture());
        assertThat(sql.getValue()).contains("source_strategy_name", "source_date_range_start", "source_date_range_end");
        assertThat(values.getValue()).contains("趋势策略", LocalDate.of(2024, 1, 2), LocalDate.of(2024, 6, 30));
    }

    @Test
    void mapsFrozenStrategyMetadataForOwnedSessionReads() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = rowWithMetadata();
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<SimulatorSessionRecord>>any(), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<SimulatorSessionRecord> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });

        var repository = new JdbcSimulatorSessionRepository(jdbc, new ObjectMapper());
        var listed = repository.listByOwner("owner-1", 20).get(0);
        var loaded = repository.findByIdForOwner("sims_1", "owner-1").orElseThrow();

        assertMetadata(listed);
        assertMetadata(loaded);
    }

    @Test
    void deletesSessionChildrenBeforeTheSessionRowAndKeepsTheLedger() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any())).thenReturn(1);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        boolean deleted = new JdbcSimulatorSessionRepository(jdbc, new ObjectMapper())
                .deleteByIdForOwner("sims_1", "owner-1");

        assertThat(deleted).isTrue();
        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(7)).update(sql.capture(), any(Object[].class));
        var statements = sql.getAllValues();
        assertThat(statements.get(0)).contains("simulator_catch_up_jobs");
        assertThat(statements.get(6)).contains("DELETE FROM simulator_sessions", "owner_id");
        // 划拨/结算流水必须保留，供资金对账
        assertThat(statements).noneMatch(statement -> statement.contains("simulator_capital_ledger"));
    }

    @Test
    void skipsDeletionWhenTheSessionBelongsToAnotherUser() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any())).thenReturn(0);

        boolean deleted = new JdbcSimulatorSessionRepository(jdbc, new ObjectMapper())
                .deleteByIdForOwner("sims_1", "owner-2");

        assertThat(deleted).isFalse();
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void detectsInFlightAdvancesAndCatchUpJobs() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(), any())).thenReturn(true);

        boolean inFlight = new JdbcSimulatorSessionRepository(jdbc, new ObjectMapper()).hasInFlightWork("sims_1");

        assertThat(inFlight).isTrue();
        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(sql.capture(), eq(Boolean.class), any(), any());
        assertThat(sql.getValue()).contains("simulator_day_advances", "simulator_catch_up_jobs", "QUEUED", "RUNNING");
    }

    private static void assertMetadata(SimulatorSessionRecord session) {
        assertThat(session.sourceStrategyName()).isEqualTo("趋势策略");
        assertThat(session.sourceDateRangeStart()).isEqualTo(LocalDate.of(2024, 1, 2));
        assertThat(session.sourceDateRangeEnd()).isEqualTo(LocalDate.of(2024, 6, 30));
    }

    private static ResultSet rowWithMetadata() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("sims_1");
        when(row.getString("owner_id")).thenReturn("owner-1");
        when(row.getString("strategy_version_id")).thenReturn("sv-1");
        when(row.getString("source_backtest_run_id")).thenReturn("bt_1");
        when(row.getString("status")).thenReturn("CREATED");
        when(row.getString("source_strategy_name")).thenReturn("趋势策略");
        when(row.getObject("source_date_range_start", LocalDate.class)).thenReturn(LocalDate.of(2024, 1, 2));
        when(row.getObject("source_date_range_end", LocalDate.class)).thenReturn(LocalDate.of(2024, 6, 30));
        when(row.getObject("start_date", LocalDate.class)).thenReturn(LocalDate.of(2024, 7, 1));
        when(row.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.of(2026, 10, 3, 0, 0, 0, 0, ZoneOffset.UTC));
        when(row.getObject("updated_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.of(2026, 10, 3, 0, 0, 0, 0, ZoneOffset.UTC));
        when(row.getBigDecimal("initial_capital")).thenReturn(new BigDecimal("100000"));
        when(row.getLong("portfolio_state_version")).thenReturn(0L);
        return row;
    }

    private static SimulatorSessionRecord session() {
        OffsetDateTime now = OffsetDateTime.of(2026, 10, 3, 0, 0, 0, 0, ZoneOffset.UTC);
        return new SimulatorSessionRecord("sims_1", "owner-1", "sv-1", "bt_1", "CREATED",
                "qwesdk_callback_v1", java.util.Map.of(), List.of("000651"), java.util.Map.of(), java.util.Map.of(),
                "code", "sha256:x", new BigDecimal("100000"), LocalDate.of(2024, 7, 1), null,
                SimulatorSessionService.initialPortfolioState(new BigDecimal("100000")), 0L, "1.0.14",
                SimulatorSessionService.AGREEMENT_VERSION, now, now, "趋势策略",
                LocalDate.of(2024, 1, 2), LocalDate.of(2024, 6, 30));
    }
}
