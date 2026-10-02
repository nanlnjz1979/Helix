package com.helix.quant.template;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class JdbcTemplateReviewRepository implements TemplateReviewRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcTemplateReviewRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<TemplateReviewRecord> findReviewing() {
        return jdbc.query(reviewSelect() + " WHERE v.status = 'reviewing' "
                        + "ORDER BY v.created_at ASC, v.id ASC",
                this::map);
    }

    @Override
    public TemplateReviewRecord findForUpdate(String templateId, String versionId) {
        return jdbc.query(reviewSelect() + " WHERE t.id = ? AND v.id = ? FOR UPDATE OF v",
                this::map, templateId, versionId).stream().findFirst()
                .orElseThrow(() -> new TemplateNotFoundException(templateId));
    }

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

    @Override
    public TemplateReviewRecord offline(String actorId, TemplateReviewRecord review, String reason) {
        jdbc.update("UPDATE template_versions SET status = 'offline', review_status = 'offline', reviewed_by = ?, "
                        + "reviewed_at = CURRENT_TIMESTAMP, offlined_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'published'",
                actorId, review.templateVersionId());
        audit(actorId, "TEMPLATE_OFFLINE", review, reason, "SUCCESS");
        return review.withDecision("offline", review.rejectionReason());
    }

    private String reviewSelect() {
        return "SELECT t.id template_id, v.id template_version_id, t.author_id, t.name, v.version_no, "
                + "v.status, v.publish_fee_points, v.rejection_reason, v.description, v.type_id, "
                + "COALESCE(tt.name, v.type_id) type_name, v.tags, v.risk_notice, v.applicable_markets, "
                + "v.applicable_frequency, v.data_requirements, v.clone_price_points, v.language, "
                + "v.sdk_type, v.minimum_sdk_version, v.risk_level, v.code_hash, v.parameter_schema, "
                + "v.code, v.qwesdk_report_summary, v.created_at FROM template_versions v "
                + "JOIN templates t ON t.id = v.template_id LEFT JOIN template_types tt ON tt.id = v.type_id";
    }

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

    private List<String> readList(String value) {
        try {
            if (value == null || value.isBlank()) return List.of();
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private Map<String, Object> readMap(String value) {
        try {
            if (value == null || value.isBlank()) return Map.of();
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    private void audit(String actorId, String action, TemplateReviewRecord review, String reason, String outcome) {
        jdbc.update("INSERT INTO audit_logs (id, actor_id, action, resource_type, resource_id, reason, outcome) "
                        + "VALUES (?, ?, ?, 'template_version', ?, ?, ?)",
                "audit_tpl_" + UUID.randomUUID().toString().replace("-", ""), actorId, action,
                review.templateVersionId(), reason, outcome);
    }
}
