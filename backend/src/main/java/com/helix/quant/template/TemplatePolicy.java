package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 模板发布政策（不可变）。
 *
 * <p>领域不变量：版本号 {@code versionNo} 为正且单调递增；同一时刻仅有一条 {@code published} 政策生效。
 * 构造时校验发布费/克隆价非负、克隆价区间合法（{@code max >= min}）、标签限制为正。</p>
 */
public record TemplatePolicy(
        int versionNo,
        BigDecimal publishFeePoints,
        BigDecimal clonePriceMin,
        BigDecimal clonePriceMax,
        int maxTagCount,
        int maxTagLength,
        String status,
        Instant effectiveAt) {

    public TemplatePolicy {
        if (versionNo <= 0) {
            throw new IllegalArgumentException("政策版本号必须为正数");
        }
        if (publishFeePoints == null || publishFeePoints.signum() < 0) {
            throw new IllegalArgumentException("发布费不能为负数");
        }
        if (clonePriceMin == null || clonePriceMin.signum() < 0) {
            throw new IllegalArgumentException("克隆最低价不能为负数");
        }
        if (clonePriceMax == null || clonePriceMax.compareTo(clonePriceMin) < 0) {
            throw new IllegalArgumentException("克隆最高价不能低于最低价");
        }
        if (maxTagCount <= 0 || maxTagLength <= 0) {
            throw new IllegalArgumentException("标签限制必须为正数");
        }
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("政策状态不能为空");
        }
    }
}
