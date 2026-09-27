package com.helix.quant.template;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.strategy.PageInfo;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class JdbcTemplateRepository implements TemplateRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcTemplateRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public TemplatePage find(String query, String riskLevel, String cursor, int pageSize) {
        int boundedSize = Math.max(1, Math.min(pageSize, 200));
        StringBuilder sql = new StringBuilder(baseQuery());
        List<Object> args = new ArrayList<>();
        if (query != null && !query.isBlank()) {
            sql.append(" AND LOWER(t.name) LIKE LOWER(?)");
            args.add("%" + query.trim() + "%");
        }
        if (riskLevel != null && !riskLevel.isBlank()) {
            sql.append(" AND v.risk_level = ?");
            args.add(riskLevel.trim());
        }
        sql.append(" ORDER BY t.created_at DESC, t.id DESC LIMIT ?");
        args.add(boundedSize);

        List<Template> items = jdbc.query(sql.toString(), this::mapTemplate, args.toArray());
        return new TemplatePage(items, new PageInfo(null, false, boundedSize, items.size()));
    }

    @Override
    public Optional<Template> findById(String templateId) {
        String sql = baseQuery() + " AND t.id = ? ORDER BY t.created_at DESC, t.id DESC LIMIT 1";
        return jdbc.query(sql, this::mapTemplate, templateId).stream().findFirst();
    }

    @Override
    public Optional<Template> findVersionById(String templateId, String versionId) {
        String sql = baseQuery() + " AND t.id = ? AND v.id = ? AND v.status = 'published' LIMIT 1";
        return jdbc.query(sql, this::mapTemplate, templateId, versionId).stream().findFirst();
    }

    @Override
    public Optional<TemplateCloneSource> findCloneSource(String templateId) {
        String sql = "SELECT t.id, t.name, t.author_id, v.id AS template_version_id, v.version_no, v.status, "
                + "v.language, v.sdk_type, v.minimum_sdk_version, v.risk_level, v.code_hash, "
                + "v.parameter_schema, v.code, v.clone_price_points FROM templates t JOIN template_versions v ON v.template_id = t.id "
                + "WHERE t.id = ? AND v.status = 'published' "
                + "AND v.version_no = (SELECT MAX(v2.version_no) FROM template_versions v2 "
                + "WHERE v2.template_id = t.id AND v2.status = 'published') LIMIT 1";
        return jdbc.query(sql, (rs, rowNum) -> new TemplateCloneSource(
                rs.getString("template_version_id"), mapTemplate(rs, rowNum), rs.getString("code"),
                rs.getString("author_id"), rs.getBigDecimal("clone_price_points")), templateId)
                .stream().findFirst();
    }

    @Override
    public Optional<TemplateCloneSource> findCloneSource(String templateId, String versionId) {
        String sql = "SELECT t.id, t.name, t.author_id, v.id AS template_version_id, v.version_no, v.status, "
                + "v.language, v.sdk_type, v.minimum_sdk_version, v.risk_level, v.code_hash, "
                + "v.parameter_schema, v.code, v.clone_price_points FROM templates t JOIN template_versions v ON v.template_id = t.id "
                + "WHERE t.id = ? AND v.id = ? AND v.status = 'published' LIMIT 1";
        return jdbc.query(sql, (rs, rowNum) -> new TemplateCloneSource(
                rs.getString("template_version_id"), mapTemplate(rs, rowNum), rs.getString("code"),
                rs.getString("author_id"), rs.getBigDecimal("clone_price_points")), templateId, versionId)
                .stream().findFirst();
    }

    private String baseQuery() {
        return "SELECT t.id, t.name, v.version_no, v.status, v.language, v.sdk_type, "
                + "v.minimum_sdk_version, v.risk_level, v.code_hash, v.parameter_schema "
                + "FROM templates t JOIN template_versions v ON v.template_id = t.id "
                + "WHERE v.status IN ('published', 'offline') "
                + "AND v.version_no = (SELECT MAX(v2.version_no) FROM template_versions v2 "
                + "WHERE v2.template_id = t.id AND v2.status IN ('published', 'offline'))";
    }

    private Template mapTemplate(ResultSet rs, int rowNum) throws SQLException {
        return new Template(
                rs.getString("id"),
                rs.getString("name"),
                Integer.toString(rs.getInt("version_no")),
                "offline".equals(rs.getString("status")) ? "offline" : "published",
                rs.getString("risk_level"),
                rs.getString("language"),
                rs.getString("sdk_type"),
                rs.getString("minimum_sdk_version"),
                rs.getString("code_hash"),
                readSchema(rs.getString("parameter_schema")));
    }

    private Map<String, Object> readSchema(String value) {
        try {
            if (value == null || value.isBlank()) return Map.of();
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("模板参数 Schema 损坏", exception);
        }
    }
}
