package com.helix.quant.admin;

/** 数据集版本的持久化端口。 */
public interface AdminDatasetRepository {
    /** 列出全部数据集版本。 */
    AdminDatasetPage findAll();

    /** 登记一个版本；同 id+version 幂等（hash 不同则冲突）。 */
    AdminDatasetSummary register(DatasetAdminRequest request, String actorId);

    /** 执行生命周期状态迁移，带乐观并发校验。 */
    AdminDatasetSummary transition(String datasetId, String version, String targetStatus, String reason, String actorId);
}
