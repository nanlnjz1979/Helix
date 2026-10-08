package com.helix.quant.template;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 模板草稿/版本提交请求体。
 *
 * @param typeId           模板类型 ID，必须指向启用中的类型
 * @param tags             标签列表，受当前政策的数量/长度限制
 * @param clonePricePoints 克隆价，须落在当前政策区间内
 * @param parameterSchema  参数 Schema
 */
public record TemplateSubmissionRequest(
        String name,
        String description,
        String typeId,
        List<String> tags,
        String riskLevel,
        String language,
        String sdkType,
        String minimumSdkVersion,
        String code,
        Map<String, Object> parameterSchema,
        BigDecimal clonePricePoints) {
}
