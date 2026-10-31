package com.helix.quant.backtest;

import java.util.Optional;

/**
 * 回测目录（策略版本 / 数据集版本 / 模板版本）只读仓储。
 *
 * <p>用于报价与提交前校验被引用版本是否存在、可用。返回 {@link Optional#empty()} 表示
 * 对应版本不存在或不可用。</p>
 */
public interface BacktestCatalogRepository {
    Optional<StrategyVersionRecord> findStrategyVersion(String strategyVersionId);

    Optional<DatasetVersionRecord> findDatasetVersion(String datasetId, String version);

    /** Selects the newest ready version of a dataset family for an auxiliary role. */
    Optional<DatasetVersionRecord> findLatestReadyDataset(String datasetId);

    Optional<TemplateVersionRecord> findTemplateVersion(String templateVersionId);
}
