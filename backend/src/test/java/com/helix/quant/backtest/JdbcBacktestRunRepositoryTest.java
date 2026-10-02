package com.helix.quant.backtest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcBacktestRunRepositoryTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void usesCatalogStrategyNameForLegacyRunWithoutSnapshotName() throws Exception {
        BacktestRunResponse run = listOneRun("{}", "趋势策略");
        Map<String, Object> response = objectMapper.convertValue(run, new TypeReference<>() { });

        assertThat(response).containsEntry("strategyName", "趋势策略");
    }

    @Test
    void preservesFrozenStrategyNameOverCurrentCatalogName() throws Exception {
        BacktestRunResponse run = listOneRun("{\"strategyName\":\"旧策略名称\"}", "现在的策略名称");
        Map<String, Object> response = objectMapper.convertValue(run, new TypeReference<>() { });

        assertThat(response).containsEntry("strategyName", "旧策略名称");
    }

    private BacktestRunResponse listOneRun(String requestSnapshot, String catalogName) throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getString("run_id")).thenReturn("bt-1234567890");
        when(row.getString("owner_id")).thenReturn("owner-1");
        when(row.getString("strategy_version_id")).thenReturn("sv-1");
        when(row.getString("status")).thenReturn("succeeded");
        when(row.getString("request_json")).thenReturn(requestSnapshot);
        when(row.getString("catalog_strategy_name")).thenReturn(catalogName);
        doAnswer(invocation -> {
            RowMapper<BacktestRunResponse> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        }).when(jdbc).query(anyString(), ArgumentMatchers.<RowMapper<BacktestRunResponse>>any(), any(Object[].class));

        return new JdbcBacktestRunRepository(jdbc, objectMapper)
                .findPage("owner-1", "succeeded", null, 50).items().get(0);
    }
}
