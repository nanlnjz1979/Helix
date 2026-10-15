package com.helix.quant.template;

import java.util.List;

/**
 * 模板提交与审核记录仓储契约。
 *
 * <p>草稿/版本创建、提交审核、撤回、删除均以 {@code ownerId} 校验模板归属；
 * 提交审核时仅允许 {@code draft} 版本转入 {@code reviewing}，撤回则只允许 {@code reviewing} 退回 {@code draft}。</p>
 */
public interface TemplateSubmissionRepository {
    /** 取当前生效政策（与 {@link TemplateAdminConfigurationRepository#currentPolicy()} 同源）。 */
    TemplatePolicy currentPolicy();

    /** 创建模板及其 1 号草稿版本。 */
    TemplateSubmissionResponse createDraft(String ownerId, TemplateSubmissionRequest request,
                                            TemplatePolicy policy);

    /** 在已有模板下追加一个新草稿版本（版本号 MAX+1）。 */
    TemplateSubmissionResponse createVersion(String ownerId, String templateId,
                                              TemplateSubmissionRequest request, TemplatePolicy policy);

    /** 把草稿版本提交审核（{@code draft} → {@code reviewing}）。 */
    TemplateSubmissionResponse submitReview(String ownerId, String templateId, String versionId,
                                             TemplatePolicy policy);

    /** 撤回审核中的版本（{@code reviewing} → {@code draft}），并清掉待审记录以便再次提交。 */
    TemplateSubmissionResponse withdrawReview(String ownerId, String templateId, String versionId);

    /** 删除草稿/驳回版本；若删完该模板一个版本都不剩，连模板行一起删除。 */
    void deleteVersion(String ownerId, String templateId, String versionId);

    /** 列出当前用户提交的模板及版本。 */
    List<TemplateSubmissionResponse> findMine(String ownerId);

    /** 列出某模板的审核流水。 */
    List<TemplateSubmission> findReviews(String ownerId, String templateId);
}
