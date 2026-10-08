package com.helix.quant.entitlement;

/**
 * 数据集访问授权判定（越权防护边界）。
 *
 * <p>判定维度为 数据集 + 版本 + 主体：授权可授予 PUBLIC（所有人）、特定 USER 或特定 CATEGORY（人员类别），
 * 且仅在有效期内生效。hasAccess 供调用方做非抛异常的探测，requireAccess 在无权时抛
 * {@link DatasetAuthorizationDeniedException}。</p>
 */
public interface DatasetAuthorizationChecker {
    /** 无权限即抛 {@link DatasetAuthorizationDeniedException}。 */
    void requireAccess(String userId, String datasetId, String datasetVersion);

    /** 返回是否允许访问；任一入参为空按拒绝处理。 */
    boolean hasAccess(String userId, String datasetId, String datasetVersion);
}
