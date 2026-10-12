package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 审核视角的模板版本完整快照（含源码与 Schema）。
 *
 * <p>只有审核决定相关的字段（{@code status} / {@code rejectionReason} / {@code reviewedAt} /
 * {@code reviewedByName}）会随决定变化，其余视为不可变。决定后由仓库<b>回读</b>该行返回，
 * 而不是在内存里拼一个"决定后"的副本——回读拿到的审核时间与审核人才是库里真实的值。</p>
 *
 * <p>列表接口不返回这个记录（它带完整源码，积压时很重），只给
 * {@link TemplateReviewSummary}；要看代码走详情接口。</p>
 *
 * @param authorName 作者显示名（用户名优先，回退邮箱）；作者已被删除时为 null
 * @param reviewedAt 最后一次审核/下线时间；尚未处理时为 null
 * @param reviewedByName 做出决定的管理员显示名；尚未处理时为 null
 */
public record TemplateReviewRecord(
        String templateId,
        String templateVersionId,
        String authorId,
        String authorName,
        String name,
        int versionNo,
        String status,
        BigDecimal publishFeePoints,
        String rejectionReason,
        String description,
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
        OffsetDateTime createdAt,
        OffsetDateTime reviewedAt,
        String reviewedByName) {

    public TemplateReviewRecord {
        tags = tags == null ? List.of() : List.copyOf(tags);
        applicableMarkets = applicableMarkets == null ? List.of() : List.copyOf(applicableMarkets);
        parameterSchema = parameterSchema == null ? Map.of() : Map.copyOf(parameterSchema);
        qwesdkReportSummary = qwesdkReportSummary == null ? Map.of() : Map.copyOf(qwesdkReportSummary);
    }

    /** 精简构造器：只关心决定相关字段的场景（如测试）。 */
    public TemplateReviewRecord(String templateId, String templateVersionId, String authorId,
                                String name, int versionNo, String status,
                                BigDecimal publishFeePoints, String rejectionReason) {
        this(templateId, templateVersionId, authorId, null, name, versionNo, status, publishFeePoints,
                rejectionReason, null, List.of(), null, List.of(), null, null,
                BigDecimal.ZERO, null, null, null, null, null, Map.of(), null, Map.of(), null, null, null);
    }
}
