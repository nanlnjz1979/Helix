package com.helix.quant.template;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcTemplateAdminConfigurationRepository implements TemplateAdminConfigurationRepository {
    private final JdbcOperations jdbc;

    public JdbcTemplateAdminConfigurationRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public TemplatePolicy currentPolicy() {
        return jdbc.query("SELECT version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status, effective_at "
                        + "FROM template_policy_versions WHERE status = 'published' ORDER BY version_no DESC LIMIT 1",
                (rs, rowNum) -> new TemplatePolicy(rs.getInt("version_no"), rs.getBigDecimal("publish_fee_points"),
                        rs.getBigDecimal("clone_price_min"), rs.getBigDecimal("clone_price_max"), rs.getInt("max_tag_count"),
                        rs.getInt("max_tag_length"), rs.getString("status"), rs.getObject("effective_at", OffsetDateTime.class).toInstant()))
                .stream().findFirst().orElseThrow(() -> new TemplateValidationException("模板发布政策尚未配置"));
    }

    @Override
    @Transactional
    public TemplatePolicy createPolicy(String actorId, TemplatePolicyRequest request) {
        TemplatePolicy policy = new TemplatePolicy(nextVersion(), request.publishFeePoints(), request.clonePriceMin(),
                request.clonePriceMax(), request.maxTagCount(), request.maxTagLength(), "draft", null);
        jdbc.update("INSERT INTO template_policy_versions "
                        + "(id, version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'draft')",
                "tpl_policy_" + UUID.randomUUID().toString().replace("-", ""), policy.versionNo(), policy.publishFeePoints(),
                policy.clonePriceMin(), policy.clonePriceMax(), policy.maxTagCount(), policy.maxTagLength());
        return policy;
    }

    @Override
    @Transactional
    public TemplatePolicy publishPolicy(String actorId, int versionNo) {
        int updated = jdbc.update("UPDATE template_policy_versions SET status = 'published', effective_at = CURRENT_TIMESTAMP, published_by = ? "
                        + "WHERE version_no = ? AND status = 'draft'", actorId, versionNo);
        if (updated != 1) throw new TemplateValidationException("模板政策不存在或已发布");
        return jdbc.query("SELECT version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status, effective_at "
                        + "FROM template_policy_versions WHERE version_no = ?", (rs, rowNum) -> new TemplatePolicy(
                        rs.getInt("version_no"), rs.getBigDecimal("publish_fee_points"), rs.getBigDecimal("clone_price_min"),
                        rs.getBigDecimal("clone_price_max"), rs.getInt("max_tag_count"), rs.getInt("max_tag_length"),
                        rs.getString("status"), rs.getObject("effective_at", OffsetDateTime.class).toInstant()), versionNo)
                .stream().findFirst().orElseThrow(() -> new TemplateValidationException("模板政策发布失败"));
    }

    @Override
    public List<TemplateType> listTypes() {
        return jdbc.query("SELECT id, code, name, description, status, sort_order FROM template_types ORDER BY sort_order, code",
                (rs, rowNum) -> new TemplateType(rs.getString("id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("description"), rs.getString("status"), rs.getInt("sort_order")));
    }

    @Override
    public TemplateType createType(TemplateTypeRequest request) {
        String id = "tpl_type_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO template_types (id, code, name, description, status, sort_order) VALUES (?, ?, ?, ?, 'active', ?)",
                id, request.code(), request.name(), request.description(), request.sortOrder());
        return new TemplateType(id, request.code(), request.name(), request.description(), "active", request.sortOrder());
    }

    @Override
    public TemplateType updateType(String typeId, TemplateTypeRequest request) {
        int updated = jdbc.update("UPDATE template_types SET code = ?, name = ?, description = ?, sort_order = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                request.code(), request.name(), request.description(), request.sortOrder(), typeId);
        if (updated != 1) throw new TemplateNotFoundException(typeId);
        return new TemplateType(typeId, request.code(), request.name(), request.description(), "active", request.sortOrder());
    }

    @Override
    public TemplateType disableType(String typeId) {
        int updated = jdbc.update("UPDATE template_types SET status = 'disabled', updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                typeId);
        if (updated != 1) throw new TemplateNotFoundException(typeId);
        return jdbc.query("SELECT id, code, name, description, status, sort_order FROM template_types WHERE id = ?",
                (rs, rowNum) -> new TemplateType(rs.getString("id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("description"), rs.getString("status"), rs.getInt("sort_order")), typeId)
                .stream().findFirst().orElseThrow(() -> new TemplateNotFoundException(typeId));
    }

    private int nextVersion() {
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(version_no), 0) + 1 FROM template_policy_versions", Integer.class);
        return next == null ? 1 : next;
    }
}
