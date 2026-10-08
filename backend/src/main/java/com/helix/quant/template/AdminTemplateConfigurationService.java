package com.helix.quant.template;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 模板后台配置服务：发布政策与模板类型的增改查。对空请求做前置校验后委托仓储。
 */
@Service
public class AdminTemplateConfigurationService {
    private final TemplateAdminConfigurationRepository repository;

    public AdminTemplateConfigurationService(TemplateAdminConfigurationRepository repository) {
        this.repository = repository;
    }

    /** 取当前生效政策。 */
    public TemplatePolicy currentPolicy() {
        return repository.currentPolicy();
    }

    /** 新建草稿政策。 */
    public TemplatePolicy createPolicy(String actorId, TemplatePolicyRequest request) {
        if (request == null) throw new TemplateValidationException("模板政策不能为空");
        return repository.createPolicy(actorId, request);
    }

    /** 发布指定版本号的政策使其生效。 */
    public TemplatePolicy publishPolicy(String actorId, int versionNo) {
        return repository.publishPolicy(actorId, versionNo);
    }

    /** 列出全部模板类型。 */
    public List<TemplateType> listTypes() {
        return repository.listTypes();
    }

    /** 新建模板类型。 */
    public TemplateType createType(TemplateTypeRequest request) {
        if (request == null) throw new TemplateValidationException("模板类型不能为空");
        return repository.createType(request);
    }

    /** 更新模板类型。 */
    public TemplateType updateType(String typeId, TemplateTypeRequest request) {
        return repository.updateType(typeId, request);
    }

    /** 停用模板类型。 */
    public TemplateType disableType(String typeId) {
        return repository.disableType(typeId);
    }
}
