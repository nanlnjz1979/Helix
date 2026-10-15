package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 模板提交/版本操作返回体。
 *
 * @param templateVersionId 模板版本 ID
 * @param versionNo         版本号
 * @param status            版本状态
 * @param publishFeePoints  该版本绑定的发布费
 * @param clonePricePoints  克隆价
 * @param tags              标签
 * @param rejectionReason   驳回原因，未驳回时为 {@code null}
 * @param cloneCount        该版本被克隆成功的次数（不含自克隆）
 * @param earnedPoints      该版本累计为作者带来的积分收益（不含自克隆）
 */
public record TemplateSubmissionResponse(
        String templateId,
        String templateVersionId,
        String name,
        int versionNo,
        String status,
        BigDecimal publishFeePoints,
        BigDecimal clonePricePoints,
        List<String> tags,
        String rejectionReason,
        OffsetDateTime createdAt,
        long cloneCount,
        BigDecimal earnedPoints) {
}
