package com.helix.quant.backtest;

public interface DatasetCatalogService {
    DatasetVersionPage listReady(String userId);

    DatasetQualitySummary getQuality(String userId, String datasetId, String version);

    default DatasetVersionPage listReady() {
        return listReady(null);
    }
}
