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
}
