package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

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

    public TemplateReviewRecord withDecision(String nextStatus, String nextRejectionReason) {
        return new TemplateReviewRecord(templateId, templateVersionId, authorId, name, versionNo,
                nextStatus, publishFeePoints, nextRejectionReason, description, typeId, typeName,
                tags, riskNotice, applicableMarkets, applicableFrequency, dataRequirements,
                clonePricePoints, language, sdkType, minimumSdkVersion, riskLevel, codeHash,
                parameterSchema, code, qwesdkReportSummary, createdAt);
    }
}
