package com.helix.quant.template;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class JdbcTemplateSubmissionRepository implements TemplateSubmissionRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcTemplateSubmissionRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public TemplatePolicy currentPolicy() {
        return jdbc.query("SELECT version_no, publish_fee_points, clone_price_min, clone_price_max, "
                        + "max_tag_count, max_tag_length, status, effective_at FROM template_policy_versions "
                        + "WHERE status = 'published' ORDER BY version_no DESC LIMIT 1",
                (rs, rowNum) -> new TemplatePolicy(rs.getInt("version_no"), rs.getBigDecimal("publish_fee_points"),
                        rs.getBigDecimal("clone_price_min"), rs.getBigDecimal("clone_price_max"),
                        rs.getInt("max_tag_count"), rs.getInt("max_tag_length"), rs.getString("status"),
                        rs.getObject("effective_at", OffsetDateTime.class).toInstant()))
                .stream().findFirst().orElseThrow(() -> new TemplateValidationException("模板发布政策尚未配置"));
    }

    @Override
    public boolean activeTypeExists(String typeId) {
        return !jdbc.query("SELECT id FROM template_types WHERE id = ? AND status = 'active'",
                (rs, rowNum) -> rs.getString("id"), typeId).isEmpty();
    }

    @Override
    @Transactional
    public TemplateSubmissionResponse createDraft(String ownerId, TemplateSubmissionRequest request,
                                                   TemplatePolicy policy) {
        String templateId = "tpl_" + UUID.randomUUID().toString().replace("-", "");
        String versionId = "tplv_" + UUID.randomUUID().toString().replace("-", "");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("INSERT INTO templates (id, name, category, author_id, created_at) VALUES (?, ?, ?, ?, ?)",
                templateId, request.name(), request.typeId(), ownerId, now);
        insertVersion(templateId, versionId, 1, request, policy, now);
        return toResponse(templateId, versionId, 1, "draft", request, BigDecimal.ZERO, null, now);
    }

    @Override
    @Transactional
    public TemplateSubmissionResponse createVersion(String ownerId, String templateId,
                                                     TemplateSubmissionRequest request, TemplatePolicy policy) {
        Integer owned = jdbc.queryForObject("SELECT COUNT(*) FROM templates WHERE id = ? AND author_id = ?",
                Integer.class, templateId, ownerId);
        if (owned == null || owned == 0) throw new TemplateNotFoundException(templateId);
        Integer nextVersion = jdbc.queryForObject("SELECT COALESCE(MAX(version_no), 0) + 1 FROM template_versions WHERE template_id = ?",
                Integer.class, templateId);
        if (nextVersion == null) throw new TemplateValidationException("模板版本号计算失败");
        String versionId = "tplv_" + UUID.randomUUID().toString().replace("-", "");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("UPDATE templates SET name = ? WHERE id = ? AND author_id = ?", request.name(), templateId, ownerId);
        insertVersion(templateId, versionId, nextVersion, request, policy, now);
        return toResponse(templateId, versionId, nextVersion, "draft", request, BigDecimal.ZERO, null, now);
    }

    @Override
    public TemplateSubmissionResponse submitReview(String ownerId, String templateId, String versionId,
                                                    TemplatePolicy policy) {
        return jdbc.query("SELECT v.version_no, t.name, v.clone_price_points, v.tags, v.created_at, v.status, "
                        + "v.rejection_reason FROM template_versions v JOIN templates t ON t.id = v.template_id "
                        + "WHERE t.id = ? AND t.author_id = ? AND v.id = ? FOR UPDATE",
                (rs, rowNum) -> new ExistingVersion(rs.getInt("version_no"), rs.getString("name"), rs.getString("clone_price_points"),
                        rs.getString("tags"), rs.getObject("created_at", OffsetDateTime.class), rs.getString("status"),
                        rs.getString("rejection_reason")), templateId, ownerId, versionId).stream()
                .findFirst().orElseThrow(() -> new TemplateNotFoundException(templateId))
                .toSubmissionResponse(templateId, versionId, policy, jdbc, objectMapper);
    }

    @Override
    public List<TemplateSubmissionResponse> findMine(String ownerId) {
        return jdbc.query("SELECT t.id template_id, t.name, v.id template_version_id, v.version_no, "
                        + "v.status, v.publish_fee_points, v.clone_price_points, v.tags, v.rejection_reason, v.created_at "
                        + "FROM templates t JOIN template_versions v ON v.template_id = t.id "
                        + "WHERE t.author_id = ? ORDER BY t.created_at DESC, v.version_no DESC",
                (rs, rowNum) -> new TemplateSubmissionResponse(rs.getString("template_id"),
                        rs.getString("template_version_id"), rs.getString("name"), rs.getInt("version_no"),
                        rs.getString("status"), rs.getBigDecimal("publish_fee_points"),
                        rs.getBigDecimal("clone_price_points"), readTags(objectMapper, rs.getString("tags")),
                        rs.getString("rejection_reason"), rs.getObject("created_at", OffsetDateTime.class)), ownerId);
    }

    @Override
    public List<TemplateSubmission> findReviews(String ownerId, String templateId) {
        return jdbc.query("SELECT r.id, r.template_version_id, r.status, r.qwesdk_report_summary, "
                        + "r.decision_reason, r.submitted_at, r.decided_at FROM template_review_submissions r "
                        + "JOIN template_versions v ON v.id = r.template_version_id "
                        + "JOIN templates t ON t.id = v.template_id "
                        + "WHERE t.author_id = ? AND t.id = ? ORDER BY r.submitted_at DESC",
                (rs, rowNum) -> new TemplateSubmission(rs.getString("id"), templateId,
                        rs.getString("template_version_id"), TemplateStatus.valueOf(rs.getString("status").toUpperCase()),
                        BigDecimal.ZERO, rs.getString("qwesdk_report_summary"), rs.getString("decision_reason"),
                        rs.getObject("submitted_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("decided_at", OffsetDateTime.class) == null ? null : rs.getObject("decided_at", OffsetDateTime.class).toInstant()),
                ownerId, templateId);
    }

    private void insertVersion(String templateId, String versionId, int versionNo,
                               TemplateSubmissionRequest request, TemplatePolicy policy, OffsetDateTime now) {
        jdbc.update("INSERT INTO template_versions "
                        + "(id, template_id, version_no, status, language, sdk_type, minimum_sdk_version, risk_level, code_hash, parameter_schema, code, type_id, tags, description, clone_price_points, publish_fee_points, policy_version_id, review_status, created_at) "
                        + "VALUES (?, ?, ?, 'draft', ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, CAST(? AS jsonb), ?, ?, 0, "
                        + "(SELECT id FROM template_policy_versions WHERE version_no = ?), 'draft', ?)",
                versionId, templateId, versionNo, request.language(), request.sdkType(), request.minimumSdkVersion(),
                request.riskLevel(), sha256(request.code()), json(request.parameterSchema()), request.code(), request.typeId(),
                json(request.tags()), request.description(), request.clonePricePoints(), policy.versionNo(), now);
    }

    private TemplateSubmissionResponse toResponse(String templateId, String versionId, int versionNo, String status,
                                                   TemplateSubmissionRequest request, BigDecimal publishFee,
                                                   String rejectionReason, OffsetDateTime createdAt) {
        return new TemplateSubmissionResponse(templateId, versionId, request.name(), versionNo, status, publishFee,
                request.clonePricePoints(), request.tags(), rejectionReason, createdAt);
    }

    private static List<String> readTags(ObjectMapper objectMapper, String value) {
        try {
            if (value == null || value.isBlank()) return List.of();
            return objectMapper.readValue(value, objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException exception) {
            throw new TemplateValidationException("模板参数格式不合法");
        }
    }

    private String sha256(String code) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "sha256:" + java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    private record ExistingVersion(int versionNo, String name, String clonePrice, String tags, OffsetDateTime createdAt,
                                   String status, String rejectionReason) {
        TemplateSubmissionResponse toSubmissionResponse(String templateId, String versionId, TemplatePolicy policy,
                                                        JdbcOperations jdbc, ObjectMapper objectMapper) {
            if (!"draft".equals(status)) {
                throw new TemplateValidationException("当前模板版本不能提交审核");
            }
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            jdbc.update("UPDATE template_versions SET status = 'reviewing', review_status = 'reviewing', "
                            + "publish_fee_points = ?, policy_version_id = (SELECT id FROM template_policy_versions WHERE version_no = ?), "
                            + "rejection_reason = NULL WHERE id = ?",
                    policy.publishFeePoints(), policy.versionNo(), versionId);
            jdbc.update("INSERT INTO template_review_submissions "
                            + "(id, template_version_id, submitter_id, status, publish_fee_ledger_key, submitted_at) "
                            + "SELECT ?, ?, t.author_id, 'reviewing', ?, ? FROM templates t WHERE t.id = ?",
                    "review_" + UUID.randomUUID().toString().replace("-", ""), versionId,
                    "TEMPLATE_PUBLISH_HOLD:" + versionId, now, templateId);
            return new TemplateSubmissionResponse(templateId, versionId, name, versionNo, "reviewing",
                    policy.publishFeePoints(), new BigDecimal(clonePrice), readTags(objectMapper, tags), null, createdAt);
        }
    }
}
