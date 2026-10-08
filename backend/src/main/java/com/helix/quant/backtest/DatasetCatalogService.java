package com.helix.quant.backtest;

/**
 * 数据集目录读取端口。
 *
 * <p>{@code listReady} 只返回 lifecycle/quality 均 ready、Manifest 合规且当前用户有权限的数据集版本；
 * {@code getQuality} 返回单版本质量摘要，对无权限用户抛授权拒绝。默认方法 {@code listReady()} 用于
 * 兼容未启用用户维度的调用方。
 */
public interface DatasetCatalogService {
    DatasetVersionPage listReady(String userId);

    DatasetQualitySummary getQuality(String userId, String datasetId, String version);

    default DatasetVersionPage listReady() {
        return listReady(null);
    }
}
