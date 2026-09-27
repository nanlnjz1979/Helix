package com.helix.quant.template;

import java.util.List;

public interface TemplateAdminConfigurationRepository {
    TemplatePolicy currentPolicy();

    TemplatePolicy createPolicy(String actorId, TemplatePolicyRequest request);

    TemplatePolicy publishPolicy(String actorId, int versionNo);

    List<TemplateType> listTypes();

    TemplateType createType(TemplateTypeRequest request);

    TemplateType updateType(String typeId, TemplateTypeRequest request);

    TemplateType disableType(String typeId);
}
