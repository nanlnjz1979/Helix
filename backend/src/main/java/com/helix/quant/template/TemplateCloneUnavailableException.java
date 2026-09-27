package com.helix.quant.template;

public class TemplateCloneUnavailableException extends RuntimeException {
    public TemplateCloneUnavailableException(String templateId) {
        super("模板源码尚未就绪，暂时无法克隆: " + templateId);
    }
}
