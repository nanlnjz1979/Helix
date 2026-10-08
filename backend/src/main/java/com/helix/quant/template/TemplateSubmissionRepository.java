package com.helix.quant.template;

import java.util.List;

/**
 * 模板提交与审核记录仓储契约。
 *
 * <p>草稿/版本创建、提交审核均以 {@code ownerId} 校验模板归属；
 * 提交审核时仅允许 {@code draft} 版本转入 {@code reviewing}。</p>
 */
public interface TemplateSubmissionRepository {
    /** 取当前生效政策（与 {@link TemplateAdminConfigurationRepository#currentPolicy()} 同源）。 */
    TemplatePolicy currentPolicy();

    /** 判断给定类型 ID 是否为启用中的类型。 */
    boolean activeTypeExists(String typeId);

    /** 创建模板及其 1 号草稿版本。 */
    TemplateSubmissionResponse createDraft(String ownerId, TemplateSubmissionRequest request,
                                            TemplatePolicy policy);

    /** 在已有模板下追加一个新草稿版本（版本号 MAX+1）。 */
    TemplateSubmissionResponse createVersion(String ownerId, String templateId,
                                              TemplateSubmissionRequest request, TemplatePolicy policy);

    /** 把草稿版本提交审核（{@code draft} → {@code reviewing}）。 */
    TemplateSubmissionResponse submitReview(String ownerId, String templateId, String versionId,
                                             TemplatePolicy policy);

    /** 列出当前用户提交的模板及版本。 */
    List<TemplateSubmissionResponse> findMine(String ownerId);

    /** 列出某模板的审核流水。 */
    List<TemplateSubmission> findReviews(String ownerId, String templateId);
}
