package com.helix.quant.template;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import com.helix.quant.system.Ids;

/**
 * 模板审核仓储的 JDBC 实现。
 *
 * <p>审核状态变更以 {@code WHERE status = 'reviewing'/'published'} 作为乐观并发保护，
 * 并同步更新 {@code template_review_submissions} 与写入审计日志。</p>
 */
@Repository
public class JdbcTemplateReviewRepository implements TemplateReviewRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcTemplateReviewRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** 列出待审版本，按提交时间正序（先到先审）。 */
    @Override
    public List<TemplateReviewRecord> findReviewing() {
        return jdbc.query(reviewSelect() + " WHERE v.status = 'reviewing' "
                        + "ORDER BY v.created_at ASC, v.id ASC",
                this::map);
    }

    /** 取版本记录并加行锁（{@code FOR UPDATE OF v}），用于审核决定前的读取与并发保护。 */
    @Override
    public TemplateReviewRecord findForUpdate(String templateId, String versionId) {
        return jdbc.query(reviewSelect() + " WHERE t.id = ? AND v.id = ? FOR UPDATE OF v",
                this::map, templateId, versionId).stream().findFirst()
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
    }

    /** 通过：把版本置为已发布并清空驳回原因，同步审核提交记录，最后写审计。 */
    @Override
    public TemplateReviewRecord approve(String actorId, TemplateReviewRecord review) {
        jdbc.update("UPDATE template_versions SET status = 'published', review_status = 'published', "
                        + "reviewed_by = ?, reviewed_at = CURRENT_TIMESTAMP, published_at = CURRENT_TIMESTAMP, rejection_reason = NULL "
                        + "WHERE id = ? AND status = 'reviewing'", actorId, review.templateVersionId());
        jdbc.update("UPDATE template_review_submissions SET reviewer_id = ?, status = 'published', "
                        + "decision_reason = 'approved', decided_at = CURRENT_TIMESTAMP WHERE template_version_id = ? AND status = 'reviewing'",
                actorId, review.templateVersionId());
        audit(actorId, "TEMPLATE_APPROVE", review, "审核通过", "SUCCESS");
        return review.withDecision("published", null);
    }

    /** 驳回：把版本置为已驳回并记录原因，同步审核提交记录，最后写审计。 */
    @Override
    public TemplateReviewRecord reject(String actorId, TemplateReviewRecord review, String reason) {
        jdbc.update("UPDATE template_versions SET status = 'rejected', review_status = 'rejected', reviewed_by = ?, "
                        + "reviewed_at = CURRENT_TIMESTAMP, rejection_reason = ? WHERE id = ? AND status = 'reviewing'",
                actorId, reason, review.templateVersionId());
        jdbc.update("UPDATE template_review_submissions SET reviewer_id = ?, status = 'rejected', decision_reason = ?, "
                        + "decided_at = CURRENT_TIMESTAMP WHERE template_version_id = ? AND status = 'reviewing'",
                actorId, reason, review.templateVersionId());
        audit(actorId, "TEMPLATE_REJECT", review, reason, "SUCCESS");
        return review.withDecision("rejected", reason);
    }

    /** 下线：仅当版本仍为 {@code published} 时更新成功，写审计后返回下线态记录。 */
    @Override
    public TemplateReviewRecord offline(String actorId, TemplateReviewRecord review, String reason) {
        jdbc.update("UPDATE template_versions SET status = 'offline', review_status = 'offline', reviewed_by = ?, "
                        + "reviewed_at = CURRENT_TIMESTAMP, offlined_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'published'",
                actorId, review.templateVersionId());
        audit(actorId, "TEMPLATE_OFFLINE", review, reason, "SUCCESS");
        return review.withDecision("offline", review.rejectionReason());
    }

    /** 审核记录查询的公共 SELECT 片段（含模板类型名称兜底）。 */
    private String reviewSelect() {
        return "SELECT t.id template_id, v.id template_version_id, t.author_id, t.name, v.version_no, "
                + "v.status, v.publish_fee_points, v.rejection_reason, v.description, v.type_id, "
                + "COALESCE(tt.name, v.type_id) type_name, v.tags, v.risk_notice, v.applicable_markets, "
                + "v.applicable_frequency, v.data_requirements, v.clone_price_points, v.language, "
                + "v.sdk_type, v.minimum_sdk_version, v.risk_level, v.code_hash, v.parameter_schema, "
                + "v.code, v.qwesdk_report_summary, v.created_at FROM template_versions v "
                + "JOIN templates t ON t.id = v.template_id LEFT JOIN template_types tt ON tt.id = v.type_id";
    }

    /** 行映射：把 jsonb 文本字段解析为列表/映射。 */
    private TemplateReviewRecord map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new TemplateReviewRecord(rs.getString("template_id"), rs.getString("template_version_id"),
                rs.getString("author_id"), rs.getString("name"), rs.getInt("version_no"), rs.getString("status"),
                rs.getBigDecimal("publish_fee_points"), rs.getString("rejection_reason"),
                rs.getString("description"), rs.getString("type_id"), rs.getString("type_name"),
                readList(rs.getString("tags")), rs.getString("risk_notice"),
                readList(rs.getString("applicable_markets")), rs.getString("applicable_frequency"),
                rs.getString("data_requirements"), rs.getBigDecimal("clone_price_points"),
                rs.getString("language"), rs.getString("sdk_type"), rs.getString("minimum_sdk_version"),
                rs.getString("risk_level"), rs.getString("code_hash"), readMap(rs.getString("parameter_schema")),
                rs.getString("code"), readMap(rs.getString("qwesdk_report_summary")),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    /** 解析 jsonb 字符串列表；空值或损坏时返回空列表（容错，不阻断审核列表展示）。 */
    private List<String> readList(String value) {
        try {
            if (value == null || value.isBlank()) return List.of();
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    /** 解析 jsonb 对象；空值或损坏时返回空映射（容错）。 */
    private Map<String, Object> readMap(String value) {
        try {
            if (value == null || value.isBlank()) return Map.of();
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    /** 写模板版本维度的审计日志。 */
    private void audit(String actorId, String action, TemplateReviewRecord review, String reason, String outcome) {
        jdbc.update("INSERT INTO audit_logs (id, actor_id, action, resource_type, resource_id, reason, outcome) "
                        + "VALUES (?, ?, ?, 'template_version', ?, ?, ?)",
                Ids.generate("audit_tpl_"), actorId, action,
                review.templateVersionId(), reason, outcome);
    }
}
