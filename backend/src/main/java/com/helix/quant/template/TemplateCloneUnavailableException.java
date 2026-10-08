package com.helix.quant.template;

/**
 * 模板已发布但源码尚未就绪（如仍在生成）时抛出，映射为 HTTP 403。
 */
public class TemplateCloneUnavailableException extends RuntimeException {
    public TemplateCloneUnavailableException(String templateId) {
        super("模板源码尚未就绪，暂时无法克隆: " + templateId);
    }
}
