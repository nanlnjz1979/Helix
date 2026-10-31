package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

class JdbcAdminDatasetRepositoryTest {
    @Test
    void registersDatasetWithOneBoundValuePerInsertPlaceholder() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        AtomicInteger queryCount = new AtomicInteger();
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> queryCount.getAndIncrement() == 0
                        ? List.of()
                        : List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcAdminDatasetRepository(jdbc).register(new DatasetAdminRequest(
                " dataset ", " v1 ", "sha256:abc", "前复权",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true), "admin");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.times(2)).update(sql.capture(), arguments.capture());

        String insertSql = sql.getAllValues().get(0);
        assertThat(insertSql.chars().filter(character -> character == '?').count())
                .isEqualTo(arguments.getAllValues().get(0).length);
    }

    @Test
    void publishingDatasetCreatesPublicBacktestAuthorization() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(summary()), List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcAdminDatasetRepository(jdbc).transition(
                "dataset", "v1", "ready", "质量检查通过", "admin");

        ArgumentCaptor<String> statements = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(3)).update(statements.capture(), any(Object[].class));
        assertThat(statements.getAllValues().get(1))
                .contains("INSERT INTO dataset_authorizations")
                .contains("'PUBLIC'")
                .contains("'BACKTEST'");
    }

    @Test
    void findPageAppliesFiltersCompositeOrderAndOffset() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        AdminDatasetPage page = new JdbcAdminDatasetRepository(jdbc)
                .findPage(new AdminDatasetQuery("codex", "ready", "warning", "immutable_table", null, 2, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());

        assertThat(sql.getValue())
                .contains("LOWER(dv.id) LIKE ?")
                .contains("dv.lifecycle_status = ?")
                .contains("dv.quality_status = ?")
                .contains("dv.storage_mode = ?")
                .contains("CASE dv.lifecycle_status")
                .contains("LIMIT ? OFFSET ?");
        // 筛选参数按顺序拼接后，再追加 LIMIT(pageSize) 与 OFFSET((page-1)*pageSize)。
        assertThat(arguments.getValue()).containsExactly("%codex%", "ready", "warning", "immutable_table", 50, 50);
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.pageSize()).isEqualTo(50);
    }

    @Test
    void registerPassesDisplayNameToInsert() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        AtomicInteger queryCount = new AtomicInteger();
        // 第一次查询（已存在校验）返回空；登记后的 findOne 回读返回摘要。
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> queryCount.getAndIncrement() == 0 ? List.of() : List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcAdminDatasetRepository(jdbc).register(new DatasetAdminRequest(
                "dataset", "v1", "sha256:abc", "none",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true, "v1", Map.of(), Map.of(),
                LocalDate.parse("2026-01-02"), LocalDate.parse("2026-01-02"), Map.of(), "immutable_table", "A股日线"), "admin");

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.times(2)).update(anyString(), arguments.capture());
        assertThat(arguments.getAllValues().get(0)).contains("A股日线");
    }

    @Test
    void findPageGroupedByDatasetUsesDistinctOnAndCountsDatasets() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        new JdbcAdminDatasetRepository(jdbc)
                .findPage(new AdminDatasetQuery(null, null, null, null, "dataset", 1, 50));

        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(countSql.capture(), eq(Long.class), any(Object[].class));
        assertThat(countSql.getValue()).contains("COUNT(DISTINCT dv.id)");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue())
                .contains("DISTINCT ON (dv.id)")
                .contains("COUNT(*) OVER (PARTITION BY dv.id) AS version_count")
                .contains("CASE t.lifecycle_status")
                .contains("t.updated_at DESC");
    }

    @Test
    void findPageFiltersBacktestExecutableByManifestCapabilityBeforePagination() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        new JdbcAdminDatasetRepository(jdbc).findPage(new AdminDatasetQuery(
                null, null, "ready", "ready", null, null, null,
                "backtest_executable", 2, 50));

        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(countSql.capture(), eq(Long.class), any(Object[].class));
        assertThat(countSql.getValue())
                .contains("dv.schema_version = 'v1'")
                .contains("#>> '{capabilities,backtestDailyExecution}' = 'true'")
                .contains("#>> '{capabilities,catalogOnly}' = 'false'");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());
        assertThat(sql.getValue()).contains("LIMIT ? OFFSET ?");
        assertThat(arguments.getValue()).containsExactly("ready", "ready", 50, 50);
    }

    @Test
    void findPageFiltersCatalogOnlyAndLegacyCapabilities() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        JdbcAdminDatasetRepository repository = new JdbcAdminDatasetRepository(jdbc);

        repository.findPage(new AdminDatasetQuery(null, null, null, null, null, null, null,
                "catalog_only", 1, 50));
        repository.findPage(new AdminDatasetQuery(null, null, null, null, null, null, null,
                "legacy", 1, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getAllValues().get(0))
                .contains("dv.schema_version = 'v2'")
                .contains("#>> '{capabilities,catalogOnly}' = 'true'");
        assertThat(sql.getAllValues().get(1)).contains("dv.schema_version = 'v1'");
    }

    @Test
    void findPageFiltersByAdjustmentMode() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        new JdbcAdminDatasetRepository(jdbc)
                .findPage(new AdminDatasetQuery(null, null, null, null, null, "hfq", null, 1, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), arguments.capture());

        assertThat(sql.getValue()).contains("dv.adjustment_mode = ?");
        assertThat(arguments.getValue()).containsExactly("hfq", 50, 0);
    }

    @Test
    void deleteRemovesAuthorizationsThenVersionAndAudits() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcAdminDatasetRepository(jdbc).delete("dataset", "v1", "登记错误", "admin");

        ArgumentCaptor<String> statements = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.times(3)).update(statements.capture(), arguments.capture());
        // 先删授权行（有外键指向版本行），再删版本行，最后落审计。
        assertThat(statements.getAllValues().get(0)).contains("DELETE FROM dataset_authorizations");
        assertThat(statements.getAllValues().get(1)).contains("DELETE FROM dataset_versions");
        assertThat(statements.getAllValues().get(2)).contains("INSERT INTO audit_logs");
        assertThat(arguments.getAllValues().get(2)).contains("DATASET_DELETED", "dataset:v1", "登记错误");
    }

    @Test
    void updateMetadataClearsBlankFieldsAndKeepsOmittedOnes() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        // 显示名传空串 = 清空；市场传 null = 保持原值 CN_A_SHARE；频率改成 1m。
        new JdbcAdminDatasetRepository(jdbc).updateMetadata("dataset", "v1",
                new DatasetMetadataUpdateRequest("", null, "1m"), "admin");

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.times(2)).update(anyString(), arguments.capture());
        assertThat(arguments.getAllValues().get(0))
                .containsExactly(null, "CN_A_SHARE", "1m", "dataset", "v1");
        assertThat(arguments.getAllValues().get(1)).contains("DATASET_METADATA_UPDATED");
    }

    private static AdminDatasetSummary summary() {
        return new AdminDatasetSummary("dataset", "v1", "sha256:abc", "前复权",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), "ready", "registered",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai", "available", null,
                null, true, OffsetDateTime.parse("2026-08-26T00:00:00Z"),
                OffsetDateTime.parse("2026-08-26T00:00:00Z"));
    }
}
