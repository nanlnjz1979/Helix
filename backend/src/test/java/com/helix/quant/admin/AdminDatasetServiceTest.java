package com.helix.quant.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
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
    void registrationAcceptsCompositeDatasetBundle() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();

        assertThatCode(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .doesNotThrowAnyException();
        verify(repository).register(any(DatasetAdminRequest.class), org.mockito.ArgumentMatchers.eq("admin"));
    }

    @Test
    void registrationRejectsCompositeBundleWithWrongSourceType() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();
        bundle.put("sourceType", "clickhouse");
        bundle.put("bundleHash", ManifestHashing.sha256Excluding(bundle, "bundleHash", new ObjectMapper()));

        assertThatThrownBy(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("dataset_bundle");
    }

    @Test
    void registrationRejectsCompositeBundleWithWrongStorageMode() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();
        bundle.put("storageMode", "immutable_table");
        bundle.put("bundleHash", ManifestHashing.sha256Excluding(bundle, "bundleHash", new ObjectMapper()));

        assertThatThrownBy(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("storageMode");
    }

    @Test
    void registrationRejectsCompositeBundleWithTamperedHash() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();
        bundle.put("bundleHash", "sha256:" + "0".repeat(64));

        assertThatThrownBy(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("bundle hash");
    }

    @Test
    void registrationRejectsCompositeBundleWithMissingMember() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> members = (List<Map<String, Object>>) bundle.get("members");
        members.removeIf(member -> "cn-index-daily".equals(member.get("datasetId")));
        bundle.put("bundleHash", ManifestHashing.sha256Excluding(bundle, "bundleHash", new ObjectMapper()));

        assertThatThrownBy(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("成员");
    }

    @Test
    void registrationRejectsCompositeBundleWithMismatchedCoverage() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();
        @SuppressWarnings("unchecked")
        Map<String, Object> coverage = (Map<String, Object>) bundle.get("coverage");
        // Map.of 是不可变的，构造可写副本才能模拟被篡改的产物
        Map<String, Object> tamperedCoverage = new LinkedHashMap<>(coverage);
        tamperedCoverage.put("end", "2026-11-04");
        bundle.put("coverage", tamperedCoverage);
        bundle.put("bundleHash", ManifestHashing.sha256Excluding(bundle, "bundleHash", new ObjectMapper()));

        assertThatThrownBy(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("coverage");
    }

    @Test
    void registrationRejectsBlockedCompositeBundle() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> bundle = datasetBundleManifest();
        bundle.put("qualityStatus", "blocked");
        bundle.put("bundleHash", ManifestHashing.sha256Excluding(bundle, "bundleHash", new ObjectMapper()));

        assertThatThrownBy(() -> service.register(datasetBundleRequest(bundle), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("blocked");
    }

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
    void registrationAcceptsV2ExecutionManifestWithCompleteStructureCatalog() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(true, true);

        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationAcceptsV2CatalogOnlyManifestWithoutDailyComponent() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(false, false);

        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationAcceptsVersionedBaseExecutionManifest() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseManifest(true, true, "stock_daily");

        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationAcceptsVersionedBaseAuxiliaryManifest() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseManifest(false, false, "stock_daily");

        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationAcceptsCatalogOnlyVersionedBaseWithEmptyCutoffs() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseCatalogOnlyManifest();

        // dimensions 只用于结构目录；没有执行角色时不应被要求声明物理表 cutoff。
        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationAllowsCatalogTableToDifferFromAuxiliaryExecutionTable() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseAuxiliaryManifestWithDistinctTables();

        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationRejectsAuxiliaryExecutionTableMissingFromCutoffs() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseManifest(false, false, "stock_daily");
        manifest.put("sourceCutoffs", Map.of());
        @SuppressWarnings("unchecked")
        Map<String, Object> components = (Map<String, Object>) manifest.get("components");
        Map<String, Object> financial = new LinkedHashMap<>((Map<String, Object>) components.get("financial"));
        financial.put("sourceCutoffs", Map.of());
        components.put("financial", financial);
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("executionMappings")
                .hasMessageContaining("stock_daily");
    }

    @Test
    void registrationRejectsVersionedBaseMappingsThatPointToVersionedViews() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseManifest(true, true, "qv_stock_daily");

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("qv_");
    }

    @Test
    void registrationRejectsExecutableVersionedBaseWithoutAdjustmentSources() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = versionedBaseManifest(true, true, "stock_daily");
        manifest.remove("adjustmentSources");
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("adjustmentSources");
    }

    @Test
    void registrationRejectsExecutionCapabilityWithoutDailyComponent() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(false, true);

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("daily");
    }

    @Test
    void registrationRejectsCatalogOnlyManifestThatStillDeclaresDaily() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(true, false);

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("catalogOnly");
    }

    @Test
    void registrationAcceptsCompleteCatalogWithObjectsOutsideComponents() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(true, true);
        addCatalogObject(manifest, "stock_fin");

        assertThatCode(() -> service.register(manifestRequest(manifest), "admin"))
                .doesNotThrowAnyException();
    }

    @Test
    void registrationRejectsCatalogThatOmitsAComponentTable() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(true, true);
        Map<String, Object> catalog = catalog(manifest);
        catalog.put("objects", new ArrayList<>(List.of(catalogObject("stock_fin"))));
        catalog.put("catalogHash", canonicalHash(catalog, "catalogHash"));
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("结构目录缺少日线组件表");
    }

    @Test
    void registrationRejectsTamperedStructureCatalogHash() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(true, true);
        catalog(manifest).put("catalogHash", "sha256:" + "0".repeat(64));
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("catalogHash");
    }

    @Test
    void registrationRejectsTamperedObjectDdlHash() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        Map<String, Object> manifest = hashedV2Manifest(true, true);
        object(catalog(manifest)).put("ddlHash", "sha256:" + "0".repeat(64));
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));

        assertThatThrownBy(() -> service.register(manifestRequest(manifest), "admin"))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("ddlHash");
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
    void listRejectsUnsupportedExecutionCapability() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);

        assertThatThrownBy(() -> service.list(new AdminDatasetQuery(
                null, null, null, null, null, null, null, "raw", 1, 50)))
                .isInstanceOf(AdminDatasetValidationException.class)
                .hasMessageContaining("执行能力");
    }

    @Test
    void listPassesExecutionCapabilityFilterThrough() {
        AdminDatasetRepository repository = mock(AdminDatasetRepository.class);
        AdminDatasetService service = new AdminDatasetService(repository);
        when(repository.findPage(any(AdminDatasetQuery.class)))
                .thenReturn(new AdminDatasetPage(List.of(), 0, 1, 50));

        service.list(new AdminDatasetQuery(null, null, null, null, null, null, null,
                "backtest_executable", 1, 50));

        ArgumentCaptor<AdminDatasetQuery> captor = ArgumentCaptor.forClass(AdminDatasetQuery.class);
        verify(repository).findPage(captor.capture());
        assertThat(captor.getValue().executionCapability()).isEqualTo("backtest_executable");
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

    private static DatasetAdminRequest datasetBundleRequest(Map<String, Object> bundle) {
        return new DatasetAdminRequest(
                "cn-all-in-one", "2026-11-05-b1", String.valueOf(bundle.get("bundleHash")), "hfq",
                LocalDate.parse("2016-10-31"), LocalDate.parse("2026-09-30"),
                String.valueOf(bundle.get("qualityStatus")), "stockdata", "internal-authorized",
                "CN_A_SHARE+CN_A_ETF", "1d", "Asia/Shanghai", "available", null, null, false,
                "dataset-bundle-v1", bundle, bundleComponentCoverage(),
                LocalDate.parse("2026-09-30"), LocalDate.parse("2026-09-30"),
                Map.of("financials", true, "indexConstituents", false), "bundle");
    }

    private static Map<String, Object> datasetBundleManifest() {
        List<Map<String, Object>> members = new ArrayList<>();
        members.add(bundleMember("cn-stock-daily", "primaryStockDaily", "CN_A_SHARE", "immutable_table",
                "2010-01-01", "2026-11-04"));
        members.add(bundleMember("cn-etf-daily", "primaryEtfDaily", "CN_A_ETF", "immutable_table",
                "2016-10-31", "2026-11-04"));
        members.add(bundleMember("cn-stock-dimensions", "dimensions", null, "current_view",
                "2010-01-01", "2026-11-04"));
        members.add(bundleMember("cn-sw-industry", "industry", null, "current_view",
                "2010-01-01", "2026-11-04"));
        members.add(bundleMember("cn-sw-congestion", "congestion", null, "current_view",
                "2010-01-01", "2026-11-04"));
        members.add(bundleMember("cn-index-daily", "indexDaily", null, "current_view",
                "2010-01-01", "2026-11-04"));
        members.add(bundleMember("cn-stock-financials", "financials", null, "current_view",
                "2010-01-01", "2026-09-30"));
        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("sourceType", "dataset_bundle");
        bundle.put("schemaVersion", "dataset-bundle-v1");
        bundle.put("datasetId", "cn-all-in-one");
        bundle.put("releaseVersion", "2026-11-05-b1");
        bundle.put("generatedAt", "2026-11-05T12:00:00+08:00");
        bundle.put("storageMode", "bundle");
        bundle.put("coverage", Map.of("start", "2016-10-31", "end", "2026-09-30"));
        bundle.put("qualityStatus", "ready");
        bundle.put("marketSelection", Map.of(
                "CN_A_SHARE", "cn-stock-daily", "CN_A_ETF", "cn-etf-daily"));
        bundle.put("members", members);
        bundle.put("bundleHash", ManifestHashing.sha256Excluding(bundle, "bundleHash", new ObjectMapper()));
        return bundle;
    }

    private static Map<String, Object> bundleMember(String id, String role, String market, String storageMode,
                                                     String start, String end) {
        Map<String, Object> member = new LinkedHashMap<>();
        member.put("datasetId", id);
        member.put("version", end + "-v1");
        member.put("manifestHash", "sha256:" + "1".repeat(64));
        member.put("coverage", Map.of("start", start, "end", end));
        member.put("qualityStatus", "ready");
        member.put("role", role);
        member.put("required", true);
        member.put("storageMode", storageMode);
        if (market != null) member.put("market", market);
        return member;
    }

    private static Map<String, Object> bundleComponentCoverage() {
        Map<String, Object> coverage = new LinkedHashMap<>();
        coverage.put("cn-stock-daily", Map.of("start", "2010-01-01", "end", "2026-11-04"));
        coverage.put("cn-etf-daily", Map.of("start", "2016-10-31", "end", "2026-11-04"));
        coverage.put("cn-stock-dimensions", Map.of("start", "2010-01-01", "end", "2026-11-04"));
        coverage.put("cn-sw-industry", Map.of("start", "2010-01-01", "end", "2026-11-04"));
        coverage.put("cn-sw-congestion", Map.of("start", "2010-01-01", "end", "2026-11-04"));
        coverage.put("cn-index-daily", Map.of("start", "2010-01-01", "end", "2026-11-04"));
        coverage.put("cn-stock-financials", Map.of("start", "2010-01-01", "end", "2026-09-30"));
        return coverage;
    }

    private static DatasetAdminRequest manifestRequest(Map<String, Object> manifest) {
        return new DatasetAdminRequest(
                "cn-stock-daily", "2026-08-11", String.valueOf(manifest.get("manifestHash")), "none",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-08-11"), "passed",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", "2026-08-11T22:00:00+08:00", null, false, "v2", manifest,
                Map.of("daily", Map.of("start", "2024-01-01", "end", "2026-08-11")),
                LocalDate.parse("2026-08-11"), LocalDate.parse("2026-08-11"),
                Map.of("financials", false, "indexConstituents", false),
                String.valueOf(manifest.get("storageMode")));
    }

    private static Map<String, Object> versionedBaseManifest(boolean hasDaily, boolean execution,
                                                             String mappedTable) {
        Map<String, Object> manifest = hashedV2Manifest(hasDaily, execution);
        manifest.put("storageMode", "versioned_base");
        manifest.put("sourceCutoffs", Map.of(mappedTable, "202"));
        Map<String, Object> daily = execution
                ? Map.of("none", mappedTable, "qfq", mappedTable, "hfq", mappedTable)
                : Map.of();
        Map<String, Object> auxiliary = execution
                ? Map.of()
                : Map.of("financialMetrics", mappedTable);
        manifest.put("executionMappings", Map.of("daily", daily, "auxiliary", auxiliary));
        if (!execution) {
            @SuppressWarnings("unchecked")
            Map<String, Object> components = (Map<String, Object>) manifest.get("components");
            Map<String, Object> financial = new LinkedHashMap<>(
                    (Map<String, Object>) components.get("financial"));
            financial.put("storageMode", "versioned_base");
            financial.put("sourceCutoffs", Map.of(mappedTable, "202"));
            components.put("financial", financial);
        }
        if (execution) {
            manifest.put("adjustmentSources", Map.of(
                    "none", Map.of("price", mappedTable),
                    "qfq", Map.of("price", mappedTable, "factor", mappedTable),
                    "hfq", Map.of("price", mappedTable, "factor", mappedTable)));
        }
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));
        return manifest;
    }

    private static Map<String, Object> versionedBaseCatalogOnlyManifest() {
        Map<String, Object> manifest = hashedV2Manifest(false, false);
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", new ArrayList<>(List.of(catalogObject("stock_info"))));
        catalog.put("catalogHash", canonicalHash(catalog, "catalogHash"));
        manifest.put("storageMode", "versioned_base");
        manifest.put("components", Map.of("dimensions", Map.of(
                "database", "default",
                "tables", List.of("stock_info"),
                "storageMode", "versioned_base",
                "sourceCutoffs", Map.of())));
        manifest.put("sourceCutoffs", Map.of());
        manifest.put("executionMappings", Map.of("daily", Map.of(), "auxiliary", Map.of()));
        manifest.put("structureCatalog", catalog);
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));
        return manifest;
    }

    private static Map<String, Object> versionedBaseAuxiliaryManifestWithDistinctTables() {
        Map<String, Object> manifest = hashedV2Manifest(false, false);
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", new ArrayList<>(List.of(
                catalogObject("stock_fin"), catalogObject("stock_financial_metrics"))));
        catalog.put("catalogHash", canonicalHash(catalog, "catalogHash"));
        manifest.put("storageMode", "versioned_base");
        manifest.put("components", Map.of("financial", Map.of(
                "database", "default",
                "tables", List.of("stock_fin"),
                "storageMode", "versioned_base",
                "sourceCutoffs", Map.of("stock_financial_metrics", "202"))));
        manifest.put("sourceCutoffs", Map.of("stock_financial_metrics", "202"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", Map.of("financialMetrics", "stock_financial_metrics")));
        manifest.put("structureCatalog", catalog);
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));
        return manifest;
    }

    private static Map<String, Object> hashedV2Manifest(boolean hasDaily, boolean execution) {
        Map<String, Object> object = catalogObject("stock_daily");

        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", new ArrayList<>(List.of(object)));
        catalog.put("catalogHash", canonicalHash(catalog, "catalogHash"));

        Map<String, Object> components = new LinkedHashMap<>();
        if (hasDaily) {
            components.put("daily", Map.of("database", "default", "tables", Map.of(
                    "none", "stock_daily", "qfq", "stock_daily", "hfq", "stock_daily")));
        } else {
            components.put("financial", Map.of("database", "default", "tables", List.of("stock_daily")));
        }
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("sourceType", "clickhouse");
        manifest.put("datasetId", "cn-stock-daily");
        manifest.put("releaseVersion", "2026-08-11");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "current_view");
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-08-11"));
        manifest.put("components", components);
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", execution, "catalogOnly", !execution));
        if (hasDaily) {
            String ddl = (String) object.get("ddl");
            manifest.put("componentsDdlHash", canonicalHash(Map.of(
                    "database", "default",
                    "components", Map.of("none", ddl, "qfq", ddl, "hfq", ddl)), null));
        }
        manifest.put("structureCatalog", catalog);
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));
        return manifest;
    }

    private static Map<String, Object> catalogObject(String name) {
        String ddl = "CREATE TABLE default." + name + " (code String, date Date) ENGINE=Log";
        Map<String, Object> column = new LinkedHashMap<>();
        column.put("position", 1);
        column.put("name", "code");
        column.put("type", "String");
        column.put("defaultKind", "");
        column.put("defaultExpression", "");
        column.put("comment", "");
        Map<String, Object> object = new LinkedHashMap<>();
        object.put("name", name);
        object.put("objectType", "table");
        object.put("engine", "Log");
        object.put("columns", List.of(column));
        object.put("ddl", ddl);
        object.put("semanticRole", "daily_market_data");
        object.put("pointInTimeSafe", true);
        object.put("limitations", List.of());
        object.put("ddlHash", canonicalHash(Map.of(
                "database", "default", "table", name, "ddl", ddl), null));
        return object;
    }

    @SuppressWarnings("unchecked")
    private static void addCatalogObject(Map<String, Object> manifest, String name) {
        Map<String, Object> catalog = catalog(manifest);
        ((List<Map<String, Object>>) catalog.get("objects")).add(catalogObject(name));
        catalog.put("catalogHash", canonicalHash(catalog, "catalogHash"));
        manifest.put("manifestHash", ManifestHashing.sha256(manifest, new ObjectMapper()));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> catalog(Map<String, Object> manifest) {
        return (Map<String, Object>) manifest.get("structureCatalog");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Map<String, Object> catalog) {
        return ((List<Map<String, Object>>) catalog.get("objects")).get(0);
    }

    private static String canonicalHash(Map<String, Object> payload, String omittedField) {
        Map<String, Object> value = new LinkedHashMap<>(payload);
        if (omittedField != null) value.remove(omittedField);
        try {
            ObjectMapper mapper = new ObjectMapper()
                    .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                    .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
            byte[] bytes = mapper.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
