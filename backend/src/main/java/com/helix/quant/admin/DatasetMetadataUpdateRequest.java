package com.helix.quant.admin;

/**
 * 数据集版本元数据更新请求体。
 *
 * <p>只允许改这三个展示/描述字段：id、版本、复权方式、Manifest 表名、覆盖区间与生命周期
 * 都不通过本接口修改（口径或表名变了就是另一个数据集版本，应重新登记）。
 *
 * <p>字段语义：{@code null} = 保持原值；空串 = 清空该字段。
 */
public record DatasetMetadataUpdateRequest(String displayName, String market, String frequency) {
}
