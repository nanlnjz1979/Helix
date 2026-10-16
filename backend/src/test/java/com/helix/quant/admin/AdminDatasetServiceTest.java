package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminDatasetServiceTest {
    @Test
    void registrationRejectsUnsupportedStorageMode() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.register(new DatasetAdminRequest(
                "dataset", "v1", "sha256:abc", "none",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true, "v1", Map.of(), Map.of(),
                LocalDate.parse("2026-01-02"), LocalDate.parse("2026-01-02"), Map.of(), "unsupported"), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("数据集存储类型");
    }

    @Test
    void registrationRequiresStockdataManifestMetadata() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.register(new DatasetAdminRequest(
                "dataset", "v1", "", "前复权", LocalDate.parse("2026-01-01"),
                LocalDate.parse("2026-01-02"), "ready", "stockdata", "internal",
                "CN_A_SHARE", "1d", "Asia/Shanghai", "available", null, null, true), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("manifest hash");
    }

    @Test
    void registrationRejectsMissingClickHouseManifest() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.register(new DatasetAdminRequest(
                "cn-stock-daily", "2026-08-11", "sha256:manifest", "none",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-08-11"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true, null, null, Map.of(),
                LocalDate.parse("2026-08-11"), LocalDate.parse("2026-08-11"), Map.of(),
                "immutable_table"), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("ClickHouse Manifest");
    }

    @Test
    void registrationAcceptsClickHouseTableMappingWithoutColumns() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = clickHouseManifest(Map.of(
                "none", "stock_daily_v1",
                "qfq", "stock_daily_qfq_v1",
                "hfq", "stock_daily_hfq_v1"));

        // 验收意图：固定协议字段由 Worker 负责，登记 Manifest 不需要浏览器提交 columns 白名单。
        assertThatCode(() -> service.register(new DatasetAdminRequest(
                "cn-stock-daily", "2026-08-11", ManifestHashing.sha256(manifest, new com.fasterxml.jackson.databind.ObjectMapper()), "none",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-08-11"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true, "v1", manifest, Map.of(),
                LocalDate.parse("2026-08-11"), LocalDate.parse("2026-08-11"), Map.of(),
                "immutable_table"), "admin")).doesNotThrowAnyException();
    }

    @Test
    void registrationRejectsClickHouseManifestMissingAnyDailyTable() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        for (String missingTable : new String[]{"none", "qfq", "hfq"}) {
            Map<String, Object> tables = new java.util.LinkedHashMap<>(Map.of(
                    "none", "stock_daily_v1",
                    "qfq", "stock_daily_qfq_v1",
                    "hfq", "stock_daily_hfq_v1"));
            tables.remove(missingTable);
            Map<String, Object> manifest = clickHouseManifest(tables);

            assertThatThrownBy(() -> service.register(new DatasetAdminRequest(
                    "cn-stock-daily", "2026-08-11", ManifestHashing.sha256(manifest, new com.fasterxml.jackson.databind.ObjectMapper()), "none",
                    LocalDate.parse("2024-01-01"), LocalDate.parse("2026-08-11"), "ready",
                    "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                    "available", null, null, true, "v1", manifest, Map.of(),
                    LocalDate.parse("2026-08-11"), LocalDate.parse("2026-08-11"), Map.of(),
                    "immutable_table"), "admin"))
                    .isInstanceOf(AdminDatasetValidationException.class)
                    .hasMessageContaining("ClickHouse");
        }
    }

    @Test
    void registrationRejectsClickHouseManifestWithoutCoverageRange() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = new java.util.LinkedHashMap<>(clickHouseManifest(Map.of(
                "none", "stock_daily_v1",
                "qfq", "stock_daily_qfq_v1",
                "hfq", "stock_daily_hfq_v1")));
        manifest.remove("coverage");

        assertThatThrownBy(() -> service.register(new DatasetAdminRequest(
                "cn-stock-daily", "2026-08-11", ManifestHashing.sha256(manifest, new com.fasterxml.jackson.databind.ObjectMapper()), "none",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-08-11"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true, "v1", manifest, Map.of(),
                LocalDate.parse("2026-08-11"), LocalDate.parse("2026-08-11"), Map.of(),
                "immutable_table"), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("coverage");
    }

    @Test
    void lifecycleMutationRequiresAReason() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.publish("dataset", "v1", " ", "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("操作原因");
    }

    @Test
    void registrationRejectsManifestHashThatDoesNotMatchCanonicalManifest() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = clickHouseManifest(Map.of(
                "none", "stock_daily_v1",
                "qfq", "stock_daily_qfq_v1",
                "hfq", "stock_daily_hfq_v1"));

        assertThatThrownBy(() -> service.register(new DatasetAdminRequest(
                "cn-stock-daily", "2026-08-11", "sha256:wrong", "none",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-08-11"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true, "v1", manifest, Map.of(),
                LocalDate.parse("2026-08-11"), LocalDate.parse("2026-08-11"), Map.of()), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("manifest hash");
    }

    @Test
    void listRejectsUnsupportedLifecycleFilter() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.list(new AdminDatasetQuery(null, "nope", null, null, null, 1, 50)))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("生命周期状态");
    }

    @Test
    void listRejectsPageSizeAboveCap() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.list(new AdminDatasetQuery(null, null, null, null, null, 1, 101)))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("pageSize");
    }

    @Test
    void listTrimsKeywordAndAppliesDefaultPageAndPageSize() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        when(repository.findPage(any(AdminDatasetQuery.class)))
                .thenReturn(new AdminDatasetPage(List.of(), 0, 1, 50));

        service.list(new AdminDatasetQuery("  codex  ", "ready", null, null, null, 0, 0));

        ArgumentCaptor<AdminDatasetQuery> captor = ArgumentCaptor.forClass(AdminDatasetQuery.class);
        verify(repository).findPage(captor.capture());
        AdminDatasetQuery sent = captor.getValue();
        assertThat(sent.q()).isEqualTo("codex");
        assertThat(sent.lifecycleStatus()).isEqualTo("ready");
        assertThat(sent.page()).isEqualTo(1);
        assertThat(sent.pageSize()).isEqualTo(50);
    }

    @Test
    void listRejectsUnsupportedAdjustmentFilter() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.list(new AdminDatasetQuery(null, null, null, null, null, "raw", null, 1, 50)))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("复权方式");
    }

    @Test
    void deleteRequiresAReasonAndTrimsIdentity() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        // 删除不可恢复，原因要进审计，因此必填。
        assertThatThrownBy(() -> service.delete("dataset", "v1", "   ", "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("操作原因");

        service.delete(" dataset ", " v1 ", " 登记错误 ", "admin");
        verify(repository).delete("dataset", "v1", "登记错误", "admin");
    }

    @Test
    void updateMetadataRejectsOverlongDisplayName() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.updateMetadata("dataset", "v1",
                new DatasetMetadataUpdateRequest("x".repeat(121), null, null), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("显示名");
    }

    private static Map<String, Object> clickHouseManifest(Map<String, Object> tables) {
        return Map.of(
                "datasetId", "cn-stock-daily",
                "releaseVersion", "2026-08-11",
                "sourceType", "clickhouse",
                "storageMode", "immutable_table",
                "coverage", Map.of("start", "2024-01-01", "end", "2026-08-11"),
                "components", Map.of("daily", Map.of("tables", tables)));
    }
}
