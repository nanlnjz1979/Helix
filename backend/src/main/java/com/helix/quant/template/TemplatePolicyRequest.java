package com.helix.quant.template;

import java.math.BigDecimal;

/**
 * 模板政策（发布费、克隆价区间、标签限制）的创建请求体。
 *
 * @param publishFeePoints 发布费积分
 * @param clonePriceMin    允许的克隆最低价
 * @param clonePriceMax    允许的克隆最高价
 * @param maxTagCount      单个模板最多标签数
 * @param maxTagLength     单个标签最大长度
 */
public record TemplatePolicyRequest(
        BigDecimal publishFeePoints,
        BigDecimal clonePriceMin,
        BigDecimal clonePriceMax,
        int maxTagCount,
        int maxTagLength) {
}
