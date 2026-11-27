package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DatasetExecutionAdmissionTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String STOCK_CODE = "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
    private static final String FINANCIAL_CODE =
            "AUXILIARY_ROLES = [\"financialMetrics\"]\n" + STOCK_CODE;

    @Test
    void rejectsExecutableVersionedBaseDatasetWithoutAdjustmentSources() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(false);
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("adjustmentSources");
    }

    @Test
    void rejectsVersionedBaseMappingsThatPointToVersionedViews() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true, "qv_stock_daily");
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("qv_");
    }

    @Test
    void rejectsVersionedBaseAdjustmentFactorMissingFromSourceCutoffs() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true, "stock_daily", false);
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("sourceCutoffs")
                .hasMessageContaining("fq_factor");
    }

    @Test
    void admitsCatalogOnlyVersionedBaseAuxiliaryDataset() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true);
        DatasetFixture index = auxiliaryBaseFixture();
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily"))
                .thenReturn(Optional.of(index.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, "000300.SH", null, null), strategy());

        assertThat(result.auxiliaryComponents()).extracting(AuxiliaryDatasetSummary::role)
                .containsExactly("marketIndexDaily");
        assertThat(result.auxiliaryComponents()).singleElement().satisfies(component -> {
            assertThat(component.storageMode()).isEqualTo("versioned_base");
            assertThat(component.sourceCutoffs()).containsExactlyInAnyOrderEntriesOf(
                    Map.of("index_daily", "404", "stock_index_v", "405"));
        });
    }

    @Test
    void admitsAuxiliaryVersionedBaseWhenCatalogTableDiffersFromExecutionTable() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true);
        DatasetFixture index = auxiliaryBaseFixture(
                Map.of("marketIndexDaily", "index_daily_base"),
                Map.of("index_daily_base", "404", "stock_index_v", "405"),
                List.of("index_daily", "stock_index_v"),
                List.of("index_daily", "stock_index_v", "index_daily_base"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily"))
                .thenReturn(Optional.of(index.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, "000300.SH", null, null), strategy());

        assertThat(result.auxiliaryComponents()).singleElement().satisfies(component -> {
            assertThat(component.executionMappings())
                    .containsExactly(Map.entry("marketIndexDaily", "index_daily_base"));
            assertThat(component.sourceCutoffs()).containsEntry("index_daily_base", "404");
        });
    }

    @Test
    void rejectsAuxiliaryVersionedBaseExecutionTableMissingFromCutoffs() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true);
        DatasetFixture index = auxiliaryBaseFixture(
                Map.of("marketIndexDaily", "index_daily_base"),
                Map.of("stock_index_v", "405"),
                List.of("index_daily", "stock_index_v"),
                List.of("index_daily", "stock_index_v", "index_daily_base"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily"))
                .thenReturn(Optional.of(index.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", request(primary, "000300.SH", null, null), strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("sourceCutoffs")
                .hasMessageContaining("index_daily_base");
    }

    @Test
    void rejectsFrozenAuxiliaryProjectionThatOmitsVersionedBaseFields() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true);
        DatasetFixture index = auxiliaryBaseFixture();
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findDatasetVersion(index.record().id(), index.record().version()))
                .thenReturn(Optional.of(index.record()));
        List<AuxiliaryDatasetSummary> frozen = List.of(
                legacyAuxiliarySummaryForBase(index, "marketIndexDaily", "index_daily"));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1",
                requestWithAuxiliary(primary, "000300.SH", null, frozen, "qwesdk_callback_v1"),
                strategy(), frozen))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("投影");
    }

    @Test
    void derivesIndexRolesAndIgnoresClientProvidedAuxiliarySummaries() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetAuthorizationChecker authorizations = mock(DatasetAuthorizationChecker.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture index = fixture("cn-index-daily", "2026-10-30", "timeseries", List.of(
                "index_daily", "stock_index", "stock_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily")).thenReturn(Optional.of(index.record()));
        Map<String, Object> spoofed = Map.of("role", "industryConstituents", "id", "cn-sw-industry");

        DatasetAdmissionResult result = admission(catalog, authorizations).requireExecutable(
                "user-1",
                request(primary, "000300.SH", Map.of("type", "index", "indexName", "沪深300"), List.of(spoofed)),
                strategy());

        assertThat(result.primary()).isSameAs(primary.record());
        assertThat(result.auxiliaryComponents()).extracting(AuxiliaryDatasetSummary::role)
                .containsExactlyInAnyOrder("marketIndexDaily", "indexConstituents");
        assertThat(result.auxiliaryComponents()).allSatisfy(component -> {
            assertThat(component.id()).isEqualTo("cn-index-daily");
            assertThat(component.version()).isEqualTo("2026-10-30");
            assertThat(component.manifestHash()).isEqualTo(index.record().manifestHash());
        });
        verify(authorizations).requireAccess("user-1", "cn-stock-daily", "2026-10-30");
        verify(authorizations).requireAccess("user-1", "cn-index-daily", "2026-10-30");
        verify(catalog, never()).findLatestReadyDataset("cn-sw-industry");
    }

    @Test
    void derivesIndustryRolesOnlyWhenTheStockPoolOrBuiltinNeedsThem() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture industry = fixture("cn-sw-industry", "2026-10-30", "industry", List.of(
                "sw_industry_data_v", "sw_industry_stocks_v", "sw_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-sw-industry")).thenReturn(Optional.of(industry.record()));

        DatasetAdmissionResult poolResult = admission(catalog, null).requireExecutable(
                "user-1",
                request(primary, null, Map.of("type", "sw_industry", "industryPath", List.of("电子")), null),
                strategy());
        DatasetAdmissionResult builtinResult = admission(catalog, null).requireExecutable(
                "user-1",
                requestWithAuxiliary(primary, null, null, List.of(), "qwesdk_industry_rotation_v1"),
                strategy());

        Set<String> poolRoles = poolResult.auxiliaryComponents().stream()
                .map(AuxiliaryDatasetSummary::role).collect(Collectors.toSet());
        Set<String> builtinRoles = builtinResult.auxiliaryComponents().stream()
                .map(AuxiliaryDatasetSummary::role).collect(Collectors.toSet());
        assertThat(poolRoles).containsExactlyInAnyOrder("industryClassification", "industryConstituents");
        assertThat(builtinRoles).containsExactlyInAnyOrder(
                "industryClassification", "industryConstituents", "industryIndex");
    }

    @Test
    void emptyBenchmarkAndNoPoolDoNotRequireAuxiliaryDatasets() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy());

        assertThat(result.auxiliaryComponents()).isEmpty();
        verify(catalog, never()).findLatestReadyDataset(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void admitsAStaticallyDeclaredAuxiliaryRole() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture industry = fixture("cn-sw-industry", "2026-10-30", "industry", List.of(
                "sw_industry_data_v", "sw_industry_stocks_v", "sw_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-sw-industry")).thenReturn(Optional.of(industry.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null),
                strategy("AUXILIARY_ROLES: tuple[str, ...] = (\n"
                        + "    \"industryIndex\",  # frozen style-index role\n"
                        + ")\n\n" + STOCK_CODE));

        assertThat(result.auxiliaryComponents()).extracting(AuxiliaryDatasetSummary::role)
                .containsExactly("industryIndex");
    }

    @Test
    void rejectsDynamicAuxiliaryRoleDeclaration() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES = build_roles()\n\n" + STOCK_CODE, "字面量");
    }

    @Test
    void rejectsUnknownAuxiliaryRole() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES = [\"notARole\"]\n\n" + STOCK_CODE, "未知角色");
    }

    @Test
    void rejectsDuplicateAuxiliaryRole() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES = [\"industryIndex\", \"industryIndex\"]\n\n" + STOCK_CODE, "重复角色");
    }

    @Test
    void rejectsNonStringAuxiliaryRole() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES = [\"industryIndex\", 1]\n\n" + STOCK_CODE, "字面量");
    }

    @Test
    void rejectsRepeatedAuxiliaryRoleDeclarations() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES = [\"industryIndex\"]\nAUXILIARY_ROLES = []\n\n" + STOCK_CODE,
                "只能声明一次");
    }

    @Test
    void ignoresAuxiliaryRoleDeclarationsInsideFunctions() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null),
                strategy("def configured_roles():\n    AUXILIARY_ROLES = [\"industryIndex\"]\n    return AUXILIARY_ROLES\n\n"
                        + STOCK_CODE));

        assertThat(result.auxiliaryComponents()).isEmpty();
        verify(catalog, never()).findLatestReadyDataset(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void admitsRolesAfterTripleQuotedDocstringWithCrLfAndTrailingComma() {
        String code = "\"\"\"模块说明\r\n"
                + "这里的 AUXILIARY_ROLES = [\"notARole\"] 只是文档。\r\n"
                + "\"\"\"\r\n"
                + "AUXILIARY_ROLES: tuple[str, ...] = (\r\n"
                + "    \"industryIndex\",  # frozen style-index role\r\n"
                + ")\r\n\r\n"
                + STOCK_CODE.replace("\n", "\r\n");

        assertThat(admittedAuxiliaryRoles(code)).containsExactly("industryIndex");
    }

    @Test
    void decodesEscapedAuxiliaryRoleStrings() {
        assertThat(admittedAuxiliaryRoles(
                "AUXILIARY_ROLES = [\"industry\\x49ndex\"]\n\n" + STOCK_CODE))
                .containsExactly("industryIndex");
    }

    @Test
    void rejectsUnclosedStringAnywhereInStrategyCode() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES = [\"industryIndex\"]\nBROKEN = \"unterminated",
                "字符串");
    }

    @Test
    void rejectsUnclosedBracketBeforeAuxiliaryRoleDeclaration() {
        assertAuxiliaryDeclarationRejected(
                "BROKEN = [\nAUXILIARY_ROLES = [\"industryIndex\"]\n\n" + STOCK_CODE,
                "括号");
    }

    @Test
    void rejectsMismatchedBracketBeforeAuxiliaryRoleDeclaration() {
        assertAuxiliaryDeclarationRejected(
                "BROKEN = [\nAUXILIARY_ROLES = [\"industryIndex\"]\n)\n\n" + STOCK_CODE,
                "括号");
    }

    @Test
    void rejectsAuxiliaryRolesMutationThatCannotBeStaticallyVerified() {
        assertAuxiliaryDeclarationRejected(
                "AUXILIARY_ROLES += [\"industryIndex\"]\n\n" + STOCK_CODE,
                "赋值");
    }

    @Test
    void rejectsAnAuxiliaryDatasetWithoutTheTableRequiredByItsRole() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture incompleteIndex = fixture("cn-index-daily", "2026-10-30", "timeseries", List.of("index_daily"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily"))
                .thenReturn(Optional.of(incompleteIndex.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1",
                request(primary, "000300.SH", Map.of("type", "index", "indexName", "沪深300"), null),
                strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("indexConstituents")
                .hasMessageContaining("固定执行表映射");
    }

    @Test
    void rejectsWhenRequestedRangeExceedsAnAuxiliaryDatasetCoverage() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture industry = fixture(
                "cn-sw-industry", "2026-10-30", "industry",
                List.of("sw_industry_data_v", "sw_industry_stocks_v"),
                LocalDate.parse("2024-02-01"), LocalDate.parse("2026-10-30"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-sw-industry")).thenReturn(Optional.of(industry.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1",
                request(primary, null, Map.of("type", "sw_industry", "industryPath", List.of("电子")), null),
                strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("cn-sw-industry")
                .hasMessageContaining("覆盖范围");
    }

    @Test
    void admitsPointInTimeFinancialAuxiliaryBeyondReportCoverage() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture financial = financialFixture(LocalDate.parse("2024-06-30"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-stock-financials"))
                .thenReturn(Optional.of(financial.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy(FINANCIAL_CODE));

        assertThat(result.auxiliaryComponents()).singleElement().satisfies(component -> {
            assertThat(component.role()).isEqualTo("financialMetrics");
            // 2026-10-29 登记的实际版本就标记为 false；准入不能依赖这个标记。
            assertThat(component.pointInTime()).isFalse();
            assertThat(component.coverage()).containsEntry("end", "2024-06-30");
        });
    }

    @Test
    void retryUsesTheFrozenAuxiliaryVersionInsteadOfSelectingLatest() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetAuthorizationChecker authorizations = mock(DatasetAuthorizationChecker.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture frozenIndex = fixture("cn-index-daily", "2026-10-28", "timeseries", List.of(
                "index_daily", "stock_index", "stock_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findDatasetVersion("cn-index-daily", "2026-10-28"))
                .thenReturn(Optional.of(frozenIndex.record()));
        List<AuxiliaryDatasetSummary> frozen = List.of(
                auxiliarySummary(frozenIndex, "indexConstituents"));

        DatasetAdmissionResult result = admission(catalog, authorizations).requireExecutable(
                "user-1",
                requestWithAuxiliary(primary, null, Map.of("type", "index", "indexName", "沪深300"), frozen, "qwesdk_callback_v1"),
                strategy(), frozen);

        assertThat(result.auxiliaryComponents()).containsExactlyElementsOf(frozen);
        verify(catalog, never()).findLatestReadyDataset(org.mockito.ArgumentMatchers.anyString());
        verify(authorizations).requireAccess("user-1", "cn-index-daily", "2026-10-28");
    }

    private static DatasetExecutionAdmission admission(BacktestCatalogRepository catalog,
                                                        DatasetAuthorizationChecker authorizations) {
        return new DatasetExecutionAdmission(catalog, authorizations, MAPPER);
    }

    private static StrategyVersionRecord strategy() {
        return strategy(STOCK_CODE);
    }

    private static StrategyVersionRecord strategy(String code) {
        return new StrategyVersionRecord(
                "sv-1", "strategy-1", "user-1", 1, "sha256:" + "a".repeat(64),
                "published", Map.of(), null, code, "测试策略", false);
    }

    private static void assertAuxiliaryDeclarationRejected(String code, String message) {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy(code)))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("AUXILIARY_ROLES")
                .hasMessageContaining(message);
    }

    private static List<String> admittedAuxiliaryRoles(String code) {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = fixture("cn-stock-daily", "2026-10-30", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"));
        DatasetFixture industry = fixture("cn-sw-industry", "2026-10-30", "industry", List.of(
                "sw_industry_data_v", "sw_industry_stocks_v", "sw_index_v"));
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-sw-industry"))
                .thenReturn(Optional.of(industry.record()));

        return admission(catalog, null).requireExecutable(
                "user-1", request(primary, null, null, null), strategy(code))
                .auxiliaryComponents().stream()
                .map(AuxiliaryDatasetSummary::role)
                .toList();
    }

    private static CreateBacktestRequest request(DatasetFixture primary,
                                                  String benchmark,
                                                  Map<String, Object> stockPool,
                                                  List<Map<String, Object>> spoofedAuxiliary) {
        return request(primary, benchmark, stockPool, spoofedAuxiliary, "qwesdk_callback_v1");
    }

    private static CreateBacktestRequest requestWithAuxiliary(DatasetFixture primary,
                                                               String benchmark,
                                                               Map<String, Object> stockPool,
                                                               List<AuxiliaryDatasetSummary> auxiliary,
                                                               String entryPoint) {
        return request(primary, benchmark, stockPool, auxiliary, entryPoint, false);
    }

    @SuppressWarnings("unchecked")
    private static CreateBacktestRequest request(DatasetFixture primary,
                                                  String benchmark,
                                                  Map<String, Object> stockPool,
                                                  List<Map<String, Object>> spoofedAuxiliary,
                                                  String entryPoint) {
        List<AuxiliaryDatasetSummary> auxiliary = spoofedAuxiliary == null ? null : spoofedAuxiliary.stream()
                .map(raw -> new AuxiliaryDatasetSummary(
                        String.valueOf(raw.get("role")), String.valueOf(raw.get("id")), "spoofed",
                        "sha256:" + "0".repeat(64), "sha256:" + "0".repeat(64),
                        Map.of("start", "2000-01-01", "end", "2099-01-01"),
                        "ready", false, Map.of(String.valueOf(raw.get("role")), "qv_spoofed")))
                .toList();
        return request(primary, benchmark, stockPool, auxiliary, entryPoint, true);
    }

    private static CreateBacktestRequest request(DatasetFixture primary,
                                                  String benchmark,
                                                  Map<String, Object> stockPool,
                                                  List<AuxiliaryDatasetSummary> auxiliary,
                                                  String entryPoint,
                                                  boolean typed) {
        return new CreateBacktestRequest(
                "sv-1", Map.of(), List.of(),
                new CreateBacktestRequest.Dataset(
                        primary.record().id(), primary.record().version(), primary.record().manifestHash(), "hfq"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                BigDecimal.valueOf(100_000), benchmark, null, null, entryPoint, "none", stockPool, auxiliary);
    }

    private static DatasetFixture fixture(String id, String version, String component,
                                          Map<String, String> dailyTables) {
        Map<String, Object> componentValue = new LinkedHashMap<>();
        componentValue.put("database", "default");
        componentValue.put("tables", dailyTables);
        // ETF 主行情必须声明 ETF 市场，否则市场兼容性校验会拒绝组合展开
        String market = "cn-etf-daily".equals(id) ? "CN_A_ETF" : "CN_A_SHARE";
        return fixture(id, version, component, componentValue, List.of(
                "stock_daily_v", "stock_daily_qfq_v", "stock_daily_hfq_v"), null, null, market);
    }

    private static DatasetFixture fixture(String id, String version, String component, List<String> tables) {
        return fixture(id, version, component, tables, null, null);
    }

    private static DatasetFixture fixture(String id, String version, String component, List<String> tables,
                                          LocalDate start, LocalDate end) {
        Map<String, Object> componentValue = new LinkedHashMap<>();
        componentValue.put("database", "default");
        componentValue.put("tables", tables);
        return fixture(id, version, component, componentValue, tables, start, end);
    }

    private static DatasetFixture fixture(String id, String version, String component,
                                          Object componentValue, List<String> catalogNames,
                                          LocalDate start, LocalDate end) {
        return fixture(id, version, component, componentValue, catalogNames, start, end, "CN_A_SHARE");
    }

    private static DatasetFixture fixture(String id, String version, String component,
                                          Object componentValue, List<String> catalogNames,
                                          LocalDate start, LocalDate end, String market) {
        LocalDate coverageStart = start == null ? LocalDate.parse("2024-01-01") : start;
        LocalDate coverageEnd = end == null ? LocalDate.parse("2026-10-30") : end;
        List<Map<String, Object>> objects = new ArrayList<>();
        for (String name : catalogNames) {
            objects.add(Map.of(
                    "name", name,
                    "objectType", "table",
                    "engine", "Log",
                    "columns", List.of(),
                    "ddl", "CREATE TABLE default." + name + " (code String) ENGINE=Log",
                    "ddlHash", "sha256:" + "1".repeat(64),
                    "semanticRole", "daily_market_data",
                    "pointInTimeSafe", false,
                    "limitations", List.of()));
        }
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", objects);
        catalog.put("catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_view");
        manifest.put("market", market);
        manifest.put("adjustmentModes", "daily".equals(component)
                ? List.of("none", "qfq", "hfq") : List.of());
        manifest.put("coverage", Map.of("start", coverageStart.toString(), "end", coverageEnd.toString()));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", "daily".equals(component),
                "catalogOnly", !"daily".equals(component)));
        manifest.put("components", Map.of(component, componentValue));
        manifest.put("sourceCutoffs", Map.of("stock_daily", "1"));
        Map<String, String> dailyMappings = new LinkedHashMap<>();
        if ("daily".equals(component)) {
            dailyMappings.put("none", executionTableName(id, "stock_daily_v"));
            dailyMappings.put("qfq", executionTableName(id, "stock_daily_qfq_v"));
            dailyMappings.put("hfq", executionTableName(id, "stock_daily_hfq_v"));
        }
        Map<String, String> auxiliaryMappings = new LinkedHashMap<>();
        Map<String, String> roleByLogicalTable = Map.of(
                "sw_industry_data_v", "industryClassification",
                "sw_industry_stocks_v", "industryConstituents",
                "sw_index_v", "industryIndex",
                "index_daily", "marketIndexDaily",
                "stock_index_v", "indexConstituents");
        for (String logicalTable : catalogNames) {
            String role = roleByLogicalTable.get(logicalTable);
            if (role != null) auxiliaryMappings.put(role, executionTableName(id, logicalTable));
        }
        manifest.put("executionMappings", Map.of(
                "daily", dailyMappings,
                "auxiliary", auxiliaryMappings));
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("structureCatalog", catalog);
        if ("daily".equals(component)) {
            manifest.put("componentsDdlHash", "sha256:" + "3".repeat(64));
        }
        String hash = ManifestHashing.sha256(manifest, MAPPER);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, version, hash, "hfq", coverageStart, coverageEnd, "ready", "ready", "v2",
                manifest, null, coverageEnd, coverageEnd,
                Map.of("financials", false, "indexConstituents", false), "versioned_view", id);
        return new DatasetFixture(record);
    }

    private static DatasetFixture baseFixture(boolean includeAdjustmentSources) {
        return baseFixture(includeAdjustmentSources, "stock_daily");
    }

    private static DatasetFixture baseFixture(boolean includeAdjustmentSources, String dailyTable) {
        return baseFixture(includeAdjustmentSources, dailyTable, true);
    }

    private static DatasetFixture baseFixture(boolean includeAdjustmentSources, String dailyTable,
                                              boolean includeFactorCutoff) {
        String id = "cn-stock-daily";
        String version = "2026-11-03";
        List<String> catalogNames = List.of("stock_daily", "fq_factor");
        List<Map<String, Object>> objects = new ArrayList<>();
        for (String name : catalogNames) {
            objects.add(Map.of(
                    "name", name,
                    "objectType", "table",
                    "engine", "Log",
                    "columns", List.of(),
                    "ddl", "CREATE TABLE default." + name + " (code String) ENGINE=Log",
                    "ddlHash", "sha256:" + "1".repeat(64),
                    "semanticRole", "daily_market_data",
                    "pointInTimeSafe", false,
                    "limitations", List.of()));
        }
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", objects);
        catalog.put("catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_base");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("adjustmentModes", List.of("none", "qfq", "hfq"));
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", true,
                "catalogOnly", false));
        manifest.put("components", Map.of("daily", Map.of(
                "database", "default",
                "tables", Map.of("none", dailyTable, "qfq", dailyTable, "hfq", dailyTable))));
        manifest.put("sourceCutoffs", includeFactorCutoff
                ? Map.of("stock_daily", "202", "fq_factor", "303")
                : Map.of("stock_daily", "202"));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of("none", dailyTable, "qfq", dailyTable, "hfq", dailyTable),
                "auxiliary", Map.of()));
        if (includeAdjustmentSources) {
            manifest.put("adjustmentSources", Map.of(
                    "none", Map.of("price", "stock_daily"),
                    "qfq", Map.of("price", "stock_daily", "factor", "fq_factor"),
                    "hfq", Map.of("price", "stock_daily", "factor", "fq_factor")));
        }
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("structureCatalog", catalog);
        manifest.put("componentsDdlHash", "sha256:" + "3".repeat(64));
        String hash = ManifestHashing.sha256(manifest, MAPPER);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, version, hash, "hfq", LocalDate.parse("2024-01-01"), LocalDate.parse("2026-10-30"),
                "ready", "ready", "v2", manifest, null, LocalDate.parse("2026-10-30"),
                LocalDate.parse("2026-10-30"), Map.of("financials", false, "indexConstituents", false),
                "versioned_base", id);
        return new DatasetFixture(record);
    }

    private static DatasetFixture auxiliaryBaseFixture() {
        return auxiliaryBaseFixture(
                Map.of("marketIndexDaily", "index_daily"),
                Map.of("index_daily", "404", "stock_index_v", "405"),
                List.of("index_daily", "stock_index_v"),
                List.of("index_daily", "stock_index_v"));
    }

    private static DatasetFixture auxiliaryBaseFixture(Map<String, String> auxiliaryMappings,
                                                       Map<String, String> sourceCutoffs,
                                                       List<String> componentTables,
                                                       List<String> catalogNames) {
        String id = "cn-index-daily";
        String version = "2026-11-03";
        List<Map<String, Object>> objects = catalogNames.stream().map(DatasetExecutionAdmissionTest::catalogObject).toList();
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", objects);
        catalog.put("catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "versioned_base");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("adjustmentModes", List.of());
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", false,
                "catalogOnly", true));
        manifest.put("components", Map.of("timeseries", Map.of(
                "database", "default",
                "tables", componentTables)));
        manifest.put("sourceCutoffs", sourceCutoffs);
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", auxiliaryMappings));
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("structureCatalog", catalog);
        String hash = ManifestHashing.sha256(manifest, MAPPER);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, version, hash, "none", LocalDate.parse("2024-01-01"), LocalDate.parse("2026-10-30"),
                "ready", "ready", "v2", manifest, null, LocalDate.parse("2026-10-30"),
                LocalDate.parse("2026-10-30"), Map.of("financials", false, "indexConstituents", false),
                "versioned_base", id);
        return new DatasetFixture(record);
    }

    private static Map<String, Object> catalogObject(String name) {
        return Map.of(
                "name", name,
                "objectType", "table",
                "engine", "Log",
                "columns", List.of(),
                "ddl", "CREATE TABLE default." + name + " (code String) ENGINE=Log",
                "ddlHash", "sha256:" + "1".repeat(64),
                "semanticRole", "auxiliary_data",
                "pointInTimeSafe", false,
                "limitations", List.of());
    }

    private static AuxiliaryDatasetSummary legacyAuxiliarySummaryForBase(
            DatasetFixture fixture, String role, String table) {
        DatasetVersionRecord record = fixture.record();
        Map<String, String> coverage = Map.of(
                "start", record.coverageStart().toString(), "end", record.coverageEnd().toString());
        Map<String, String> mappings = Map.of(role, table);
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", record.id());
        projection.put("version", record.version());
        projection.put("manifestHash", record.manifestHash());
        projection.put("coverage", coverage);
        projection.put("qualityStatus", record.qualityStatus());
        projection.put("pointInTime", false);
        projection.put("executionMappings", mappings);
        String projectionHash = ManifestHashing.sha256Excluding(projection, "projectionHash", MAPPER);
        return new AuxiliaryDatasetSummary(
                role, record.id(), record.version(), record.manifestHash(), projectionHash,
                coverage, record.qualityStatus(), false, mappings);
    }

    private static AuxiliaryDatasetSummary auxiliarySummary(DatasetFixture fixture, String role) {
        DatasetVersionRecord record = fixture.record();
        Map<String, String> coverage = Map.of(
                "start", record.coverageStart().toString(), "end", record.coverageEnd().toString());
        String logicalTable = switch (role) {
            case "industryClassification" -> "sw_industry_data_v";
            case "industryConstituents" -> "sw_industry_stocks_v";
            case "industryIndex" -> "sw_index_v";
            case "marketIndexDaily" -> "index_daily";
            case "indexConstituents" -> "stock_index_v";
            default -> throw new IllegalArgumentException(role);
        };
        Map<String, String> mappings = Map.of(role, executionTableName(record.id(), logicalTable));
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", record.id());
        projection.put("version", record.version());
        projection.put("manifestHash", record.manifestHash());
        projection.put("coverage", coverage);
        projection.put("qualityStatus", record.qualityStatus());
        projection.put("pointInTime", false);
        projection.put("executionMappings", mappings);
        String projectionHash = ManifestHashing.sha256Excluding(projection, "projectionHash", MAPPER);
        return new AuxiliaryDatasetSummary(
                role, record.id(), record.version(), record.manifestHash(), projectionHash,
                coverage, record.qualityStatus(), false, mappings);
    }

    private static String executionTableName(String datasetId, String logicalTable) {
        return "qv_" + datasetId.replace('-', '_') + "_" + logicalTable;
    }

    /**
     * 辅助数据集也可以用 current_view：不冻结版本，只记录表名、覆盖日期与 hash。
     *
     * <p>背景：stockdata 曾对辅助数据集强制要求 versioned_view / versioned_base，
     * 而 versioned_base 又要求每个 ReplacingMergeTree 源表配套 *_history 历史表与
     * 双写物化视图；那套表从未建过，结果所有辅助数据集发布被阻断、整条发布链路
     * 卡死。改为 current_view 后不再需要历史表。
     */
    @Test
    void admitsAuxiliaryCurrentViewWithoutSourceCutoffs() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        DatasetFixture primary = baseFixture(true);
        DatasetFixture index = auxiliaryCurrentViewFixture();
        when(catalog.findDatasetVersion(primary.record().id(), primary.record().version()))
                .thenReturn(Optional.of(primary.record()));
        when(catalog.findLatestReadyDataset("cn-index-daily"))
                .thenReturn(Optional.of(index.record()));

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", request(primary, "000300.SH", null, null), strategy());

        assertThat(result.auxiliaryComponents()).extracting(AuxiliaryDatasetSummary::role)
                .containsExactly("marketIndexDaily");
        assertThat(result.auxiliaryComponents()).singleElement().satisfies(component -> {
            assertThat(component.executionMappings())
                    .containsExactly(Map.entry("marketIndexDaily", "index_daily"));
        });
    }

    /** 财务辅助数据集：current_view，终点是最近报告期；pointInTime 刻意置 false。 */
    private static DatasetFixture financialFixture(LocalDate coverageEnd) {
        String id = "cn-stock-financials";
        String version = "2026-11-05";
        List<Map<String, Object>> objects = List.of("stock_fin", "stock_fin_v").stream()
                .map(DatasetExecutionAdmissionTest::catalogObject).toList();
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", objects);
        catalog.put("catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "current_view");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("adjustmentModes", List.of());
        manifest.put("coverage", Map.of(
                "start", "2024-01-01", "end", coverageEnd.toString()));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", false,
                "catalogOnly", true));
        manifest.put("components", Map.of("financial", Map.of(
                "database", "default",
                "tables", List.of("stock_fin", "stock_fin_v"))));
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", Map.of("financialMetrics", "stock_fin")));
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("structureCatalog", catalog);
        String hash = ManifestHashing.sha256(manifest, MAPPER);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, version, hash, "none", LocalDate.parse("2024-01-01"), coverageEnd,
                "ready", "ready", "v2", manifest, null, coverageEnd, coverageEnd,
                Map.of("financials", false, "indexConstituents", false), "current_view", id);
        return new DatasetFixture(record);
    }

    private static DatasetFixture auxiliaryCurrentViewFixture() {
        String id = "cn-index-daily";
        String version = "2026-11-03";
        List<Map<String, Object>> objects = List.of("index_daily", "stock_index_v").stream()
                .map(DatasetExecutionAdmissionTest::catalogObject).toList();
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("database", "default");
        catalog.put("objects", objects);
        catalog.put("catalogHash", "sha256:" + "2".repeat(64));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetId", id);
        manifest.put("releaseVersion", version);
        manifest.put("sourceType", "clickhouse");
        manifest.put("schemaVersion", "v2");
        manifest.put("storageMode", "current_view");
        manifest.put("market", "CN_A_SHARE");
        manifest.put("adjustmentModes", List.of());
        manifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        manifest.put("capabilities", Map.of(
                "backtestDailyExecution", false,
                "catalogOnly", true));
        manifest.put("components", Map.of("timeseries", Map.of(
                "database", "default",
                "tables", List.of("index_daily", "stock_index_v"))));
        // current_view 不声明 sourceCutoffs
        manifest.put("executionMappings", Map.of(
                "daily", Map.of(),
                "auxiliary", Map.of("marketIndexDaily", "index_daily")));
        manifest.put("pointInTime", Map.of("financials", false, "indexConstituents", false));
        manifest.put("structureCatalog", catalog);
        String hash = ManifestHashing.sha256(manifest, MAPPER);
        DatasetVersionRecord record = new DatasetVersionRecord(
                id, version, hash, "none", LocalDate.parse("2024-01-01"), LocalDate.parse("2026-10-30"),
                "ready", "ready", "v2", manifest, null, LocalDate.parse("2026-10-30"),
                LocalDate.parse("2026-10-30"), Map.of("financials", false, "indexConstituents", false),
                "current_view", id);
        return new DatasetFixture(record);
    }

    @Test
    void resolvesAllInOneBundleToStockPrimaryDataset() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        BundleFixture fixture = bundleFixture("CN_A_SHARE", "cn-stock-daily");
        when(catalog.findDatasetVersion(fixture.bundle.id(), fixture.bundle.version()))
                .thenReturn(Optional.of(fixture.bundle));
        for (DatasetVersionRecord member : fixture.members.values()) {
            when(catalog.findDatasetVersion(member.id(), member.version()))
                    .thenReturn(Optional.of(member));
        }

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", bundleRequest(fixture.bundle, List.of("000001.SZ"), null), strategy());

        assertThat(result.primary().id()).isEqualTo("cn-stock-daily");
        assertThat(result.primary().version()).isEqualTo("2026-11-04");
        assertThat(result.selectedBundle()).isNotNull();
        assertThat(result.selectedBundle().id()).isEqualTo("cn-all-in-one");
        assertThat(result.selectedBundle().version()).isEqualTo("2026-11-05-b1");
        assertThat(result.selectedBundle().bundleHash()).isEqualTo(fixture.bundle.manifestHash());
    }

    @Test
    void resolvesAllInOneBundleToEtfPrimaryDataset() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        BundleFixture fixture = bundleFixture("CN_A_ETF", "cn-etf-daily");
        when(catalog.findDatasetVersion(fixture.bundle.id(), fixture.bundle.version()))
                .thenReturn(Optional.of(fixture.bundle));
        for (DatasetVersionRecord member : fixture.members.values()) {
            when(catalog.findDatasetVersion(member.id(), member.version()))
                    .thenReturn(Optional.of(member));
        }

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", bundleRequest(fixture.bundle, List.of("510300.SH"), null), strategy());

        assertThat(result.primary().id()).isEqualTo("cn-etf-daily");
    }

    @Test
    void rejectsBundleWhenReferencedMemberIsMissing() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        BundleFixture fixture = bundleFixture("CN_A_SHARE", "cn-stock-daily");
        when(catalog.findDatasetVersion(fixture.bundle.id(), fixture.bundle.version()))
                .thenReturn(Optional.of(fixture.bundle));
        for (DatasetVersionRecord member : fixture.members.values()) {
            if ("cn-index-daily".equals(member.id())) continue;
            when(catalog.findDatasetVersion(member.id(), member.version()))
                    .thenReturn(Optional.of(member));
        }

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", bundleRequest(fixture.bundle, List.of("000001.SZ"), null), strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("BUNDLE_MEMBER_MISSING");
    }

    @Test
    void rejectsBundleWhenMemberHashDoesNotMatch() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        BundleFixture fixture = bundleFixture("CN_A_SHARE", "cn-stock-daily");
        when(catalog.findDatasetVersion(fixture.bundle.id(), fixture.bundle.version()))
                .thenReturn(Optional.of(fixture.bundle));
        for (DatasetVersionRecord member : fixture.members.values()) {
            if ("cn-stock-daily".equals(member.id())) {
                when(catalog.findDatasetVersion(member.id(), member.version()))
                        .thenReturn(Optional.of(new DatasetVersionRecord(
                                member.id(), member.version(), "sha256:" + "9".repeat(64),
                                member.adjustmentMode(), member.coverageStart(), member.coverageEnd(),
                                member.qualityStatus(), member.lifecycleStatus(), member.schemaVersion(),
                                member.manifestJson(), member.componentCoverage(),
                                member.latestCompleteTradingDate(), member.commonBacktestEnd(),
                                member.pointInTime(), member.storageMode(), member.displayName())));
                continue;
            }
            when(catalog.findDatasetVersion(member.id(), member.version()))
                    .thenReturn(Optional.of(member));
        }

        assertThatThrownBy(() -> admission(catalog, null).requireExecutable(
                "user-1", bundleRequest(fixture.bundle, List.of("000001.SZ"), null), strategy()))
                .isInstanceOf(BacktestValidationException.class)
                .hasMessageContaining("BUNDLE_MEMBER_HASH_MISMATCH");
    }

    @Test
    void bundleAuxiliaryRolesUseFrozenMemberVersions() {
        BacktestCatalogRepository catalog = mock(BacktestCatalogRepository.class);
        BundleFixture fixture = bundleFixture("CN_A_SHARE", "cn-stock-daily");
        when(catalog.findDatasetVersion(fixture.bundle.id(), fixture.bundle.version()))
                .thenReturn(Optional.of(fixture.bundle));
        for (DatasetVersionRecord member : fixture.members.values()) {
            when(catalog.findDatasetVersion(member.id(), member.version()))
                    .thenReturn(Optional.of(member));
        }

        DatasetAdmissionResult result = admission(catalog, null).requireExecutable(
                "user-1", bundleRequest(fixture.bundle, List.of("000001.SZ"), "000300.SH"), strategy());

        assertThat(result.auxiliaryComponents()).isNotEmpty();
        assertThat(result.auxiliaryComponents()).allSatisfy(component -> {
            assertThat(component.id()).isEqualTo("cn-index-daily");
            assertThat(component.version()).isEqualTo("2026-11-04");
        });
        verify(catalog, never()).findLatestReadyDataset(org.mockito.ArgumentMatchers.anyString());
    }

    /** 组合数据集（bundle）：冻结六个叶数据集版本，展开后仍走既有主/辅助准入。 */
    static final class BundleFixture {
        private final DatasetVersionRecord bundle;
        private final Map<String, DatasetVersionRecord> members;

        BundleFixture(DatasetVersionRecord bundle, Map<String, DatasetVersionRecord> members) {
            this.bundle = bundle;
            this.members = members;
        }
    }

    private static BundleFixture bundleFixture(String market, String primaryId) {
        Map<String, DatasetVersionRecord> members = new LinkedHashMap<>();
        members.put("cn-stock-daily", fixture("cn-stock-daily", "2026-11-04", "daily", Map.of(
                "none", "stock_daily_v", "qfq", "stock_daily_qfq_v", "hfq", "stock_daily_hfq_v"))
                .record());
        members.put("cn-etf-daily", fixture("cn-etf-daily", "2026-11-04", "daily", Map.of(
                "none", "etf_daily_v", "qfq", "etf_daily_qfq_v", "hfq", "etf_daily_hfq_v"))
                .record());
        members.put("cn-stock-dimensions", fixture("cn-stock-dimensions", "2026-11-04",
                "dimensions", List.of("stock_info")).record());
        members.put("cn-sw-industry", fixture("cn-sw-industry", "2026-11-04",
                "industry", List.of("sw_index_v")).record());
        members.put("cn-index-daily", fixture("cn-index-daily", "2026-11-04",
                "timeseries", List.of("index_daily")).record());
        members.put("cn-stock-financials", fixture("cn-stock-financials", "2026-11-04",
                "financial", List.of("stock_fin")).record());

        List<Map<String, Object>> memberEntries = new ArrayList<>();
        for (Map.Entry<String, DatasetVersionRecord> entry : members.entrySet()) {
            DatasetVersionRecord member = entry.getValue();
            Map<String, Object> memberEntry = new LinkedHashMap<>();
            memberEntry.put("datasetId", member.id());
            memberEntry.put("version", member.version());
            memberEntry.put("manifestHash", member.manifestHash());
            memberEntry.put("role", bundleRole(entry.getKey()));
            memberEntry.put("required", true);
            memberEntry.put("coverage", Map.of(
                    "start", member.coverageStart().toString(),
                    "end", member.coverageEnd().toString()));
            memberEntry.put("qualityStatus", "ready");
            memberEntry.put("storageMode", member.storageMode());
            if ("cn-stock-daily".equals(entry.getKey())) memberEntry.put("market", "CN_A_SHARE");
            if ("cn-etf-daily".equals(entry.getKey())) memberEntry.put("market", "CN_A_ETF");
            memberEntries.add(memberEntry);
        }

        Map<String, Object> bundleManifest = new LinkedHashMap<>();
        bundleManifest.put("sourceType", "dataset_bundle");
        bundleManifest.put("schemaVersion", "dataset-bundle-v1");
        bundleManifest.put("datasetId", "cn-all-in-one");
        bundleManifest.put("releaseVersion", "2026-11-05-b1");
        bundleManifest.put("storageMode", "bundle");
        bundleManifest.put("market", market);
        bundleManifest.put("qualityStatus", "ready");
        bundleManifest.put("coverage", Map.of("start", "2024-01-01", "end", "2026-10-30"));
        bundleManifest.put("marketSelection", Map.of(
                "CN_A_SHARE", "cn-stock-daily", "CN_A_ETF", "cn-etf-daily"));
        bundleManifest.put("members", memberEntries);
        String bundleHash = ManifestHashing.sha256Excluding(bundleManifest, "bundleHash", MAPPER);
        bundleManifest.put("bundleHash", bundleHash);

        DatasetVersionRecord bundle = new DatasetVersionRecord(
                "cn-all-in-one", "2026-11-05-b1", bundleHash, "hfq",
                LocalDate.parse("2024-01-01"), LocalDate.parse("2026-10-30"), "ready", "ready",
                "dataset-bundle-v1", bundleManifest, null,
                LocalDate.parse("2026-10-30"), LocalDate.parse("2026-10-30"),
                Map.of("financials", true, "indexConstituents", false), "bundle", "全部数据集");
        return new BundleFixture(bundle, members);
    }

    private static String bundleRole(String datasetId) {
        return switch (datasetId) {
            case "cn-stock-daily" -> "primaryStockDaily";
            case "cn-etf-daily" -> "primaryEtfDaily";
            case "cn-stock-dimensions" -> "dimensions";
            case "cn-sw-industry" -> "industry";
            case "cn-index-daily" -> "indexDaily";
            case "cn-stock-financials" -> "financials";
            default -> throw new IllegalArgumentException(datasetId);
        };
    }

    private static CreateBacktestRequest bundleRequest(DatasetVersionRecord bundle,
                                                        List<String> symbols,
                                                        String benchmark) {
        return new CreateBacktestRequest(
                "sv-1", Map.of(), symbols,
                new CreateBacktestRequest.Dataset(
                        bundle.id(), bundle.version(), bundle.manifestHash(), "hfq"),
                new CreateBacktestRequest.DateRange(
                        LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31")),
                BigDecimal.valueOf(100_000), benchmark, null, null,
                "qwesdk_callback_v1", "none", null, null);
    }

    private record DatasetFixture(DatasetVersionRecord record) {
    }
}
