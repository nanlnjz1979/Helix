package com.helix.quant.admin;

/** 数据集版本的持久化端口。 */
public interface AdminDatasetRepository {
    /** 按查询条件分页列出数据集版本。 */
    AdminDatasetPage findPage(AdminDatasetQuery query);

    /** 登记一个版本；同 id+version 幂等（hash 不同则冲突）。 */
    AdminDatasetSummary register(DatasetAdminRequest request, String actorId);

    /** 执行生命周期状态迁移，带乐观并发校验。 */
    AdminDatasetSummary transition(String datasetId, String version, String targetStatus, String reason, String actorId);

    /**
     * 硬删除一个数据集版本（连同其授权行）。
     *
     * <p>不做引用检查：历史回测/因子运行的 request 快照里仍保留该 id+version，
     * 但目录中不再有对应版本。版本不存在时抛 {@link AdminDatasetNotFoundException}。
     */
    void delete(String datasetId, String version, String reason, String actorId);

    /** 更新可编辑元数据（显示名/市场/频率）；null 表示保持原值，空串表示清空。 */
    AdminDatasetSummary updateMetadata(String datasetId, String version, DatasetMetadataUpdateRequest request, String actorId);
}
