package com.helix.quant.template;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AdminTemplateConfigurationService {
    private final TemplateAdminConfigurationRepository repository;

    public AdminTemplateConfigurationService(TemplateAdminConfigurationRepository repository) {
        this.repository = repository;
    }

    public TemplatePolicy currentPolicy() {
        return repository.currentPolicy();
    }

    public TemplatePolicy createPolicy(String actorId, TemplatePolicyRequest request) {
        if (request == null) throw new TemplateValidationException("模板政策不能为空");
        return repository.createPolicy(actorId, request);
    }

    public TemplatePolicy publishPolicy(String actorId, int versionNo) {
        return repository.publishPolicy(actorId, versionNo);
    }

    public List<TemplateType> listTypes() {
        return repository.listTypes();
    }

    public TemplateType createType(TemplateTypeRequest request) {
        if (request == null) throw new TemplateValidationException("模板类型不能为空");
        return repository.createType(request);
    }

    public TemplateType updateType(String typeId, TemplateTypeRequest request) {
        return repository.updateType(typeId, request);
    }

    public TemplateType disableType(String typeId) {
        return repository.disableType(typeId);
    }
}
