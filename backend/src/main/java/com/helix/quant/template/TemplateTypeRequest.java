package com.helix.quant.template;

/**
 * 模板类型创建/更新请求体。
 *
 * @param code        类型编码，唯一标识
 * @param name        类型名称
 * @param description 类型描述
 * @param sortOrder   排序值，越小越靠前
 */
public record TemplateTypeRequest(String code, String name, String description, int sortOrder) {
}
