package com.helix.quant.template;

/**
 * 模板不存在或已下线时抛出，映射为 HTTP 404。
 */
public class TemplateNotFoundException extends RuntimeException {
    public TemplateNotFoundException(String templateId) {
        super("模板不存在或已下线: " + templateId);
    }
}
