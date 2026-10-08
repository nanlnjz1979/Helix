package com.helix.quant.template;

import java.util.List;

/**
 * 模板后台配置契约：发布政策与模板类型。
 *
 * <p>政策版本号单调递增，同一时刻只有一条 {@code published} 政策生效。</p>
 */
public interface TemplateAdminConfigurationRepository {
    /** 取当前生效（最新 {@code published}）政策；未配置时抛 {@link TemplateValidationException}。 */
    TemplatePolicy currentPolicy();

    /** 新建一条 {@code draft} 政策（版本号取 MAX+1）。 */
    TemplatePolicy createPolicy(String actorId, TemplatePolicyRequest request);

    /** 把指定草稿政策发布为生效政策。 */
    TemplatePolicy publishPolicy(String actorId, int versionNo);

    /** 列出全部模板类型，按排序值、编码升序。 */
    List<TemplateType> listTypes();

    /** 新建模板类型（默认 {@code active}）。 */
    TemplateType createType(TemplateTypeRequest request);

    /** 更新模板类型。 */
    TemplateType updateType(String typeId, TemplateTypeRequest request);

    /** 停用模板类型（置为 {@code disabled}）。 */
    TemplateType disableType(String typeId);
}
