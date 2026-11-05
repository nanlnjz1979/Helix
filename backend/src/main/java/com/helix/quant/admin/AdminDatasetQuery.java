package com.helix.quant.admin;

/**
 * 数据集列表查询条件。
 *
 * @param q               模糊匹配数据集 id（大小写不敏感、包含匹配）
 * @param datasetId       精确匹配数据集 id（用于「按数据集聚合」视图下钻到某个数据集的历史版本）
 * @param lifecycleStatus 精确匹配生命周期状态（registered/ready/blocked/withdrawn）
 * @param qualityStatus   精确匹配质量状态（ready/warning/blocked）
 * @param storageMode     精确匹配存储类型（immutable_table/current_view/versioned_view/versioned_base）
 * @param adjustmentMode  精确匹配复权方式（none/qfq/hfq）；双口径策略需要 hfq/qfq 数据集，按此筛
 * @param groupBy         归并方式；{@code dataset} 表示按数据集 id 归并，null 表示不归并
 * @param executionCapability 执行能力：backtest_executable/catalog_only/legacy，null 表示不筛选
 * @param page            页码，1-based
 * @param pageSize        每页条数
 */
public record AdminDatasetQuery(
        String q,
        String datasetId,
        String lifecycleStatus,
        String qualityStatus,
        String storageMode,
        String adjustmentMode,
        String groupBy,
        String executionCapability,
        int page,
        int pageSize) {

    /** 兼容构造：不按执行能力筛选。 */
    public AdminDatasetQuery(String q, String datasetId, String lifecycleStatus, String qualityStatus,
                             String storageMode, String adjustmentMode, String groupBy, int page, int pageSize) {
        this(q, datasetId, lifecycleStatus, qualityStatus, storageMode, adjustmentMode, groupBy, null, page, pageSize);
    }

    /** 兼容构造：不按具体数据集下钻（{@code datasetId} 为 null），也不按复权方式或执行能力筛选。 */
    public AdminDatasetQuery(String q, String lifecycleStatus, String qualityStatus, String storageMode,
                             String groupBy, int page, int pageSize) {
        this(q, null, lifecycleStatus, qualityStatus, storageMode, null, groupBy, null, page, pageSize);
    }
}
