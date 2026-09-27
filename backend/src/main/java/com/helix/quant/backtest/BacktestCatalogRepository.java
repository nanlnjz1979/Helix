package com.helix.quant.backtest;

import java.util.Optional;

public interface BacktestCatalogRepository {
    Optional<StrategyVersionRecord> findStrategyVersion(String strategyVersionId);

    Optional<DatasetVersionRecord> findDatasetVersion(String datasetId, String version);

    Optional<TemplateVersionRecord> findTemplateVersion(String templateVersionId);
}
