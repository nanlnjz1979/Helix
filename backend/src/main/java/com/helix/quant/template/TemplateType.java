package com.helix.quant.template;

/**
 * 模板类型。
 *
 * <p>构造时校验 id/code/name/status 非空，作为领域不变量。</p>
 *
 * @param status 状态，{@code active} 可用、{@code disabled} 已停用
 */
public record TemplateType(
        String id,
        String code,
        String name,
        String description,
        String status,
        int sortOrder) {

    public TemplateType {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("模板类型标识不能为空");
        }
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("模板类型编码不能为空");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("模板类型名称不能为空");
        }
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("模板类型状态不能为空");
        }
    }
}
