package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.Instant;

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
