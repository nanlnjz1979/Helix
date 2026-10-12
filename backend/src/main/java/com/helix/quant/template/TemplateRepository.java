package com.helix.quant.template;

import java.util.Optional;

/**
 * 模板读取契约（面向 C 端展示与克隆）。
 *
 * <p>仅暴露已发布/已下线版本；每个模板取其版本号最大的那条。</p>
 */
public interface TemplateRepository {
    /** 列表查询，支持按名称模糊（{@code query}）、风险等级（{@code riskLevel}）与状态（{@code status}）过滤。 */
    TemplatePage find(String query, String riskLevel, String status, String cursor, int pageSize);

    /** 取模板当前可见版本的元信息。 */
    Optional<Template> findById(String templateId);

    /** 取指定版本（仅 {@code published}）的元信息。 */
    Optional<Template> findVersionById(String templateId, String versionId);

    /** 取模板最新发布版本作为克隆来源。 */
    Optional<TemplateCloneSource> findCloneSource(String templateId);

    /** 取指定发布版本作为克隆来源。 */
    Optional<TemplateCloneSource> findCloneSource(String templateId, String versionId);
}
