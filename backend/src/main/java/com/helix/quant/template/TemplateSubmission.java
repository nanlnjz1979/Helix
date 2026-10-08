package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 模板审核提交记录（审核流水）。构造时校验关键标识与发布费非负。
 *
 * @param status             审核状态
 * @param publishFeePoints   该次提交绑定的发布费
 * @param qweSdkReportSummary QWeSDK 静态检查报告摘要
 * @param decisionReason     审核决定原因
 */
public record TemplateSubmission(
        String id,
        String templateId,
        String templateVersionId,
        TemplateStatus status,
        BigDecimal publishFeePoints,
        String qweSdkReportSummary,
        String decisionReason,
        Instant submittedAt,
        Instant decidedAt) {

    public TemplateSubmission {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("审核提交标识不能为空");
        }
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException("模板标识不能为空");
        }
        if (templateVersionId == null || templateVersionId.isBlank()) {
            throw new IllegalArgumentException("模板版本标识不能为空");
        }
        if (status == null) {
            throw new IllegalArgumentException("审核状态不能为空");
        }
        if (publishFeePoints == null || publishFeePoints.signum() < 0) {
            throw new IllegalArgumentException("发布费积分不能为负数");
        }
    }
}
