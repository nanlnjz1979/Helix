package com.helix.quant.backtest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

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

    @Test
    void usesFrozenNameAndMarksRunWhenCatalogStrategyWasDeleted() throws Exception {
        BacktestRunResponse run = listOneRun("{\"strategyName\":\"旧策略名称\"}", "已删除策略", null, true);

        assertThat(run.strategyName()).isEqualTo("旧策略名称");
        assertThat(run.strategyDeleted()).isTrue();
    }

    @Test
    void doesNotUseDeletedCatalogNameWhenHistoricalSnapshotHasNoName() throws Exception {
        BacktestRunResponse run = listOneRun("{}", "旧目录名称", null, true);

        assertThat(run.strategyName()).isEqualTo("已删除策略");
        assertThat(run.strategyDeleted()).isTrue();
    }

    @Test
    void exposesCurrentCatalogDatasetNameWithoutRewritingTheSnapshot() throws Exception {
        BacktestRunResponse run = listOneRun("{\"dataset\":{\"id\":\"V\",\"version\":\"4\"}}", "趋势策略", "A股日线");
        Map<String, Object> response = objectMapper.convertValue(run, new TypeReference<>() { });

        assertThat(response).containsEntry("datasetDisplayName", "A股日线");
        assertThat(response.get("requestSnapshot")).isEqualTo(Map.of("dataset", Map.of("id", "V", "version", "4")));
    }

    @Test
    void countsEarlierQueuedAndSubmittingRuns() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-10-02T10:00:00Z");
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(createdAt), eq("bt_1"))).thenReturn(2);

        int ahead = new JdbcBacktestRunRepository(jdbc, objectMapper).countQueuedAhead(createdAt, "bt_1");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(sql.capture(), eq(Integer.class), eq(createdAt), eq("bt_1"));
        assertThat(ahead).isEqualTo(2);
        assertThat(sql.getValue()).contains("status IN ('queued', 'submitting')");
        assertThat(sql.getValue()).contains("(created_at, run_id) < (?, ?)");
    }

    @Test
    void locksRunWhenReadForTerminalTransition() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BacktestRunSnapshot>>any(), eq("bt_1")))
                .thenReturn(List.of());

        Optional<BacktestRunSnapshot> run = new JdbcBacktestRunRepository(jdbc, objectMapper)
                .findByIdForUpdate("bt_1");

        assertThat(run).isEmpty();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), ArgumentMatchers.<RowMapper<BacktestRunSnapshot>>any(), eq("bt_1"));
        assertThat(sql.getValue()).endsWith("FOR UPDATE");
    }

    @Test
    void refreshesCorrelationForAQueuedRunWhenItsOriginalSubmissionIsReplayed() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcBacktestRunRepository(jdbc, objectMapper).markQueued(
                "bt_1", new ExecutionGatewaySubmission("gw_new", "celery_new", "backtest"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq("gw_new"), eq("celery_new"), eq("backtest"), eq("bt_1"));
        assertThat(sql.getValue())
                .contains("status IN ('created', 'submitting', 'queued')")
                .contains("WHERE run_id = ? AND status IN ('created', 'submitting', 'queued', 'cancelling')")
                .contains("gateway_request_id = ?")
                .contains("celery_task_id = ?")
                .contains("queued_at = CURRENT_TIMESTAMP");
    }

    @Test
    void keepsCancellationStateWhenMarkQueuedRacesWithCancellation() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcBacktestRunRepository(jdbc, objectMapper).markQueued(
                "bt_1", new ExecutionGatewaySubmission("gw_1", "celery_1", "backtest"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(), any(), any(), any());
        assertThat(sql.getValue())
                .contains("ELSE status END")
                .contains("ELSE 'cancellation_requested' END")
                .contains("status IN ('created', 'submitting', 'queued', 'cancelling')");
    }

    @Test
    void readsSucceededResultReturnAndDrawdown() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getString("run_id")).thenReturn("bt-1234567890");
        when(row.getString("owner_id")).thenReturn("owner-1");
        when(row.getString("strategy_version_id")).thenReturn("sv-1");
        when(row.getString("status")).thenReturn("succeeded");
        when(row.getString("request_json")).thenReturn("{\"strategyName\":\"趋势策略\"}");
        when(row.getString("catalog_strategy_name")).thenReturn("趋势策略");
        when(row.getDouble("total_return")).thenReturn(0.128);
        when(row.getDouble("max_drawdown")).thenReturn(-0.041);
        when(row.wasNull()).thenReturn(false);
        doAnswer(invocation -> {
            RowMapper<BacktestRunResponse> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        }).when(jdbc).query(anyString(), ArgumentMatchers.<RowMapper<BacktestRunResponse>>any(), any(Object[].class));

        BacktestRunResponse run = new JdbcBacktestRunRepository(jdbc, objectMapper)
                .findPage("owner-1", "succeeded", null, 50).items().get(0);

        assertThat(run.totalReturn()).isEqualTo(0.128);
        assertThat(run.maxDrawdown()).isEqualTo(-0.041);
    }

    @Test
    void readsSucceededResultReturnAndDrawdownFromRunDetail() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getString("run_id")).thenReturn("bt-1234567890");
        when(row.getString("owner_id")).thenReturn("owner-1");
        when(row.getString("strategy_version_id")).thenReturn("sv-1");
        when(row.getString("status")).thenReturn("succeeded");
        when(row.getString("request_json")).thenReturn("{\"strategyName\":\"趋势策略\",\"pointsBalance\":{\"availablePoints\":295,\"heldPoints\":1}}");
        when(row.getString("catalog_strategy_name")).thenReturn("趋势策略");
        when(row.getString("catalog_dataset_name")).thenReturn("A股日线");
        when(row.getDouble("total_return")).thenReturn(0.128);
        when(row.getDouble("max_drawdown")).thenReturn(-0.041);
        when(row.getBigDecimal("current_available_points")).thenReturn(new BigDecimal("295"));
        when(row.getBigDecimal("current_held_points")).thenReturn(BigDecimal.ZERO);
        when(row.wasNull()).thenReturn(false);
        doAnswer(invocation -> {
            RowMapper<BacktestRunResponse> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        }).when(jdbc).query(anyString(), ArgumentMatchers.<RowMapper<BacktestRunResponse>>any(), any(Object[].class));

        BacktestRunResponse run = new JdbcBacktestRunRepository(jdbc, objectMapper)
                .findDetailByIdForOwner("bt-1234567890", "owner-1").orElseThrow();

        assertThat(run.totalReturn()).isEqualTo(0.128);
        assertThat(run.maxDrawdown()).isEqualTo(-0.041);
        assertThat(run.datasetDisplayName()).isEqualTo("A股日线");
        assertThat(run.pointsBalance())
                .containsEntry("availablePoints", new BigDecimal("295"))
                .containsEntry("heldPoints", BigDecimal.ZERO);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), ArgumentMatchers.<RowMapper<BacktestRunResponse>>any(),
                eq("bt-1234567890"), eq("owner-1"));
        assertThat(sql.getValue()).contains("LEFT JOIN backtest_results");
        assertThat(sql.getValue()).contains("LEFT JOIN points_settlements");
        assertThat(sql.getValue()).contains("LEFT JOIN points_accounts");
        assertThat(sql.getValue()).contains("r.run_id = ? AND r.owner_id = ?");
    }

    private BacktestRunResponse listOneRun(String requestSnapshot, String catalogName) throws Exception {
        return listOneRun(requestSnapshot, catalogName, null, false);
    }

    private BacktestRunResponse listOneRun(String requestSnapshot, String catalogName, String catalogDatasetName) throws Exception {
        return listOneRun(requestSnapshot, catalogName, catalogDatasetName, false);
    }

    private BacktestRunResponse listOneRun(String requestSnapshot, String catalogName, String catalogDatasetName,
                                           boolean strategyDeleted) throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getString("run_id")).thenReturn("bt-1234567890");
        when(row.getString("owner_id")).thenReturn("owner-1");
        when(row.getString("strategy_version_id")).thenReturn("sv-1");
        when(row.getString("status")).thenReturn("succeeded");
        when(row.getString("request_json")).thenReturn(requestSnapshot);
        when(row.getString("catalog_strategy_name")).thenReturn(catalogName);
        when(row.getString("catalog_dataset_name")).thenReturn(catalogDatasetName);
        when(row.getBoolean("catalog_strategy_deleted")).thenReturn(strategyDeleted);
        when(row.wasNull()).thenReturn(true);
        doAnswer(invocation -> {
            RowMapper<BacktestRunResponse> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        }).when(jdbc).query(anyString(), ArgumentMatchers.<RowMapper<BacktestRunResponse>>any(), any(Object[].class));

        return new JdbcBacktestRunRepository(jdbc, objectMapper)
                .findPage("owner-1", "succeeded", null, 50).items().get(0);
    }
}
