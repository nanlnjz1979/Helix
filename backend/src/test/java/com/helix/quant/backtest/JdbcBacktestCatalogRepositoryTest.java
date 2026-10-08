package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcBacktestCatalogRepositoryTest {
    @Test
    void mapsStrategyOwnerFromTheStrategyJoin() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("sv-draft");
        when(row.getString("strategy_id")).thenReturn("strategy-1");
        when(row.getString("strategy_owner_id")).thenReturn("user-1");
        when(row.getString("strategy_name")).thenReturn("均线突破策略");
        when(row.getInt("version_no")).thenReturn(3);
        when(row.getString("code_hash")).thenReturn("sha256:code");
        when(row.getString("status")).thenReturn("draft");
        when(row.getString("parameter_schema")).thenReturn("{}");
        when(row.getString("template_version_id")).thenReturn(null);
        when(row.getString("code")).thenReturn(null);
        when(row.getBoolean("strategy_deleted")).thenReturn(true);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<StrategyVersionRecord>>any(), eq("sv-draft")))
                .thenAnswer(invocation -> {
                    RowMapper<StrategyVersionRecord> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });

        StrategyVersionRecord result = new JdbcBacktestCatalogRepository(jdbc, new ObjectMapper())
                .findStrategyVersion("sv-draft").orElseThrow();

        assertThat(result.ownerId()).isEqualTo("user-1");
        assertThat(result.strategyName()).isEqualTo("均线突破策略");
        assertThat(result.strategyDeleted()).isTrue();
        verify(jdbc).query(ArgumentMatchers.contains("s.name AS strategy_name"),
                ArgumentMatchers.<RowMapper<StrategyVersionRecord>>any(), eq("sv-draft"));
    }

    @Test
    void onlyQueriesReadyDatasetVersionsForNewBacktests() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<DatasetVersionRecord>>any(),
                eq("data"), eq("v1"))).thenReturn(List.of());

        new JdbcBacktestCatalogRepository(jdbc, new ObjectMapper())
                .findDatasetVersion("data", "v1");

        verify(jdbc).query(ArgumentMatchers.contains("lifecycle_status = 'ready'"),
                ArgumentMatchers.<RowMapper<DatasetVersionRecord>>any(), eq("data"), eq("v1"));
    }
}
