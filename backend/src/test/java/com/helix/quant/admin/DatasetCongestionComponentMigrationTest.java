package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * catalogOnly 数据集允许 {@code congestion} 组件的数据库约束迁移测试。
 *
 * <p>Java 侧 {@code AdminDatasetService.CATALOG_COMPONENTS} 已允许 congestion，
 * 但数据库 CHECK 约束仍只认 dimensions/industry/timeseries/financial，导致
 * 登记 {@code cn-sw-congestion} 时被约束拒绝，且错误被模拟器的全局
 * {@code DataIntegrityViolationException} 处理器误报成「该交易日已有推进记录」。</p>
 */
class DatasetCongestionComponentMigrationTest {
    @Test
    void catalogOnlyConstraintAcceptsCongestionComponent() throws Exception {
        try (var input = getClass().getResourceAsStream(
                "/db/migration/V079__dataset_congestion_component.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql)
                    .contains("dataset_versions_clickhouse_manifest_check")
                    .contains("'{components,congestion}'");
        }
    }
}
