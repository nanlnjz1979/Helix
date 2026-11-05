package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class DatasetCatalogMigrationTest {
    @Test
    void addsHelixLifecycleAndStockdataMetadataWithoutRawFileStorage() throws Exception {
        String sql = new String(getClass().getResourceAsStream(
                "/db/migration/V043__dataset_catalog_management.sql").readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("lifecycle_status");
        assertThat(sql).contains("source_provider");
        assertThat(sql).doesNotContain("raw_data");
        assertThat(sql).contains("'registered', 'ready', 'blocked', 'withdrawn'");
        assertThat(sql).contains("ix_dataset_versions_lifecycle");
    }

    @Test
    void addsManifestAndComponentMetadataWithoutChangingTheOriginalReleaseContract() throws Exception {
        String sql = new String(getClass().getResourceAsStream(
                "/db/migration/V046__dataset_manifest_components.sql").readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("manifest_json");
        assertThat(sql).contains("component_coverage_json");
        assertThat(sql).contains("latest_complete_trading_date");
        assertThat(sql).contains("common_backtest_end");
        assertThat(sql).contains("point_in_time_json");
        assertThat(sql).contains("schema_version");
    }

    @Test
    void addsDatasetPermissionsToTheEffectiveAdminEntitlementPolicy() throws Exception {
        String sql = new String(getClass().getResourceAsStream(
                "/db/migration/V044__admin_dataset_permissions.sql").readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("ADMIN_DATA_READ");
        assertThat(sql).contains("ADMIN_DATA_MANAGE");
        assertThat(sql).contains("category.code = 'ADMIN'");
        assertThat(sql).contains("role_set");
    }

    @Test
    void backfillsPublicAccessOnlyForReadyDatasetsWithoutExistingBacktestAuthorization() throws Exception {
        String sql = new String(getClass().getResourceAsStream(
                "/db/migration/V045__backfill_ready_dataset_authorizations.sql").readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("dv.lifecycle_status = 'ready'")
                .contains("scope = 'BACKTEST'")
                .contains("NOT EXISTS")
                .contains("ON CONFLICT (id) DO NOTHING");
    }

    @Test
    void addsClickHouseOnlyDatasetContract() throws Exception {
        var resource = getClass().getResourceAsStream(
                "/db/migration/V048__clickhouse_only_dataset_contract.sql");
        assertThat(resource).as("V048 ClickHouse-only migration resource").isNotNull();
        String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("manifest_json")
                .contains("sourceType")
                .contains("components")
                .contains("lifecycle_status")
                .contains("UPDATE dataset_versions")
                .contains("lifecycle_status = 'blocked'")
                .contains("dataset_versions_clickhouse_manifest_check")
                .contains("CHECK")
                .contains("CREATE INDEX")
                .doesNotContain("coverage_start")
                .doesNotContain("coverage_end");
    }

    @Test
    void tightensDatasetCoverageContractInANewMigration() throws Exception {
        var resource = getClass().getResourceAsStream(
                "/db/migration/V056__tighten_clickhouse_dataset_manifest.sql");
        assertThat(resource).as("V056 dataset manifest tightening migration resource").isNotNull();
        String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check")
                .contains("'{coverage,start}'")
                .contains("'{coverage,end}'")
                .contains("coverage_start")
                .contains("coverage_end")
                .contains("dataset_versions_clickhouse_manifest_check");
    }

    @Test
    void acceptsV2ExecutionAndCatalogOnlyManifestsInANewMigration() throws Exception {
        var resource = getClass().getResourceAsStream(
                "/db/migration/V072__dataset_manifest_v2_catalog.sql");
        assertThat(resource).as("V072 dataset manifest v2 migration resource").isNotNull();
        String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check")
                .contains("'v1'")
                .contains("'v2'")
                .contains("backtestDailyExecution")
                .contains("catalogOnly")
                .contains("structureCatalog")
                .contains("catalogHash")
                .contains("componentsDdlHash")
                .contains("dimensions")
                .contains("industry")
                .contains("timeseries")
                .contains("financial");
    }

    @Test
    void addsVersionedBaseMappingsWithoutReleaseViews() throws Exception {
        var resource = getClass().getResourceAsStream(
                "/db/migration/V075__dataset_versioned_base.sql");
        assertThat(resource).as("V075 versioned base migration resource").isNotNull();
        String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("'versioned_base'")
                .contains("financialMetrics")
                .contains("adjustmentSources")
                .contains("helix_is_valid_adjustment_sources")
                .contains("source.role = 'price'")
                .containsOnlyOnce("COALESCE(execution_mappings->'daily'->source.mode")
                .contains("helix_mappings_are_frozen")
                .contains("versioned_base executionMappings 不得引用 qv_ 视图")
                .contains("components")
                .doesNotContain("jsonb_object_length")
                .contains("DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check");
    }

    @Test
    void admitsDatasetBundleArtifactType() throws Exception {
        var resource = getClass().getResourceAsStream(
                "/db/migration/V076__dataset_bundle.sql");
        assertThat(resource).as("V076 dataset bundle migration resource").isNotNull();
        String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("'bundle'")
                .contains("'dataset_bundle'")
                .contains("'dataset-bundle-v1'")
                .contains("bundleHash")
                .contains("marketSelection")
                .contains("helix_is_valid_dataset_bundle")
                .contains("jsonb_array_length(value->'members') = 6")
                .contains("'cn-stock-daily'")
                .contains("'cn-stock-financials'")
                .contains("DROP CONSTRAINT IF EXISTS dataset_versions_storage_mode_check")
                .contains("DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check");
    }

    @Test
    void addsVersionedViewMappingsAndCatalogOnlyDailyObjectSupport() throws Exception {
        var resource = getClass().getResourceAsStream(
                "/db/migration/V074__dataset_versioned_views.sql");
        assertThat(resource).as("V074 versioned view migration resource").isNotNull();
        String sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);

        assertThat(sql).contains("'versioned_view'")
                .contains("helix_is_valid_source_cutoffs")
                .contains("helix_is_valid_execution_mappings")
                .contains("jsonb_object_keys")
                .doesNotContain("jsonb_object_length")
                .contains("sourceCutoffs")
                .contains("executionMappings")
                .contains("industryClassification")
                .contains("indexConstituents")
                .contains("manifest_json #> '{components,daily}' = '{}'::jsonb")
                .contains("DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check");
    }
}
