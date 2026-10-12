package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 审核队列的行摘要：够在列表上做判断，但不含源码、参数 Schema 与 SDK 报告。
 *
 * <p>列表一次返回整条队列，如果把每条的完整源码都带上，积压时这个响应会非常重——
 * 而列表页根本用不到代码。要看内容再走详情接口取 {@link TemplateReviewRecord}。</p>
 */
public record TemplateReviewSummary(
        String templateId,
        String templateVersionId,
        String authorId,
        String authorName,
        String name,
        int versionNo,
        String status,
        BigDecimal publishFeePoints,
        String rejectionReason,
        List<String> tags,
        String riskLevel,
        String language,
        OffsetDateTime createdAt,
        OffsetDateTime reviewedAt,
        String reviewedByName) {

    public TemplateReviewSummary {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
