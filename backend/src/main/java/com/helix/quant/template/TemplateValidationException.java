package com.helix.quant.template;

/**
 * 模板入参或状态校验失败时抛出，映射为 HTTP 400。
 */
public class TemplateValidationException extends RuntimeException {
    public TemplateValidationException(String message) {
        super(message);
    }
}
