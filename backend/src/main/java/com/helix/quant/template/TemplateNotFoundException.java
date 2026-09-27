package com.helix.quant.template;

public class TemplateNotFoundException extends RuntimeException {
    public TemplateNotFoundException(String templateId) {
        super("模板不存在或已下线: " + templateId);
    }
}
