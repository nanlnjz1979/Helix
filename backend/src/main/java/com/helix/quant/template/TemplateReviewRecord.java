package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 审核视角的模板版本完整快照（含源码与 Schema）。
 *
 * <p>除审核决定相关的 {@code status}/{@code rejectionReason} 外字段均视为不可变；
 * {@link #withDecision} 用于在保留其余字段的前提下生成"决定后"的新记录。
 * 下方的精简构造器用于只关心决定字段的场景（如测试）。</p>
 */
public record TemplateReviewRecord(
        String templateId,
        String templateVersionId,
        String authorId,
        String name,
        int versionNo,
        String status,
        BigDecimal publishFeePoints,
        String rejectionReason,
        String description,
        String typeId,
        String typeName,
        List<String> tags,
        String riskNotice,
        List<String> applicableMarkets,
        String applicableFrequency,
        String dataRequirements,
        BigDecimal clonePricePoints,
        String language,
        String sdkType,
        String minimumSdkVersion,
        String riskLevel,
        String codeHash,
        Map<String, Object> parameterSchema,
        String code,
        Map<String, Object> qwesdkReportSummary,
        OffsetDateTime createdAt) {

    public TemplateReviewRecord(String templateId, String templateVersionId, String authorId,
                                String name, int versionNo, String status,
                                BigDecimal publishFeePoints, String rejectionReason) {
        this(templateId, templateVersionId, authorId, name, versionNo, status, publishFeePoints,
                rejectionReason, null, null, null, List.of(), null, List.of(), null, null,
                BigDecimal.ZERO, null, null, null, null, null, Map.of(), null, Map.of(), null);
    }

    /** 以新的状态与驳回原因生成副本，其余字段保持不变。 */
    public TemplateReviewRecord withDecision(String nextStatus, String nextRejectionReason) {
        return new TemplateReviewRecord(templateId, templateVersionId, authorId, name, versionNo,
                nextStatus, publishFeePoints, nextRejectionReason, description, typeId, typeName,
                tags, riskNotice, applicableMarkets, applicableFrequency, dataRequirements,
                clonePricePoints, language, sdkType, minimumSdkVersion, riskLevel, codeHash,
                parameterSchema, code, qwesdkReportSummary, createdAt);
    }
}
