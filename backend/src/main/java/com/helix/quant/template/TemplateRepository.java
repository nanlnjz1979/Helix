package com.helix.quant.template;

import java.util.Optional;

public interface TemplateRepository {
    TemplatePage find(String query, String riskLevel, String cursor, int pageSize);

    Optional<Template> findById(String templateId);

    Optional<Template> findVersionById(String templateId, String versionId);

    Optional<TemplateCloneSource> findCloneSource(String templateId);

    Optional<TemplateCloneSource> findCloneSource(String templateId, String versionId);
}
