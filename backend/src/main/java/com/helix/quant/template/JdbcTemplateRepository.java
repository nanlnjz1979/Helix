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

/**
 * 模板读取仓储的 JDBC 实现。
 *
 * <p>{@code catalogFrom} 取每个模板版本号最大且状态为 published/offline 的版本，
 * 因此列表/详情展示的始终是模板的最新可见版本；对外状态把 offline 透出，其余一律归为 published。</p>
 */
@Repository
public class JdbcTemplateRepository implements TemplateRepository {
    /** 可见版本的列清单，与 {@link #mapTemplate} 一一对应。 */
    private static final String VISIBLE_COLUMNS = "t.id, t.name, v.id AS template_version_id, t.created_at, "
            + "v.version_no, v.status, v.language, v.sdk_type, v.minimum_sdk_version, v.risk_level, "
            + "v.code_hash, v.parameter_schema ";

    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcTemplateRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** 列表查询：可选按名称模糊（{@code query}）、风险等级（{@code riskLevel}）与状态（{@code status}）过滤，按创建时间倒序。 */
    @Override
    public TemplatePage find(String query, String riskLevel, String status, String cursor, int pageSize) {
        int boundedSize = Math.max(1, Math.min(pageSize, 200));
        FilterClause filter = filterClause(query, riskLevel, status);

        List<Object> args = new ArrayList<>(filter.args());
        args.add(boundedSize);
        List<Template> items = jdbc.query(
                "SELECT " + VISIBLE_COLUMNS + catalogFrom() + filter.sql()
                        + " ORDER BY t.created_at DESC, t.id DESC LIMIT ?",
                this::mapTemplate, args.toArray());

        return new TemplatePage(items, new PageInfo(null, false, boundedSize, items.size()), summarize(filter));
    }

    /**
     * 目录汇总：在列表同一组过滤条件下统计总量与各状态数量。
     *
     * <p>与列表分开查一次，避免前端拿被 LIMIT 截断的当前页去冒充"目录总数"。
     * 可见状态只有 published/offline，因此 total 恒等于两者之和。</p>
     */
    private TemplateCatalogSummary summarize(FilterClause filter) {
        String sql = "SELECT COUNT(*) AS total, "
                + "COUNT(*) FILTER (WHERE v.status = 'published') AS published, "
                + "COUNT(*) FILTER (WHERE v.status = 'offline') AS offline "
                + catalogFrom() + filter.sql();
        return jdbc.queryForObject(sql, (rs, rowNum) -> new TemplateCatalogSummary(
                rs.getLong("total"), rs.getLong("published"), rs.getLong("offline")), filter.args().toArray());
    }

    /** 取模板最新可见版本的元信息。 */
    @Override
    public Optional<Template> findById(String templateId) {
        String sql = "SELECT " + VISIBLE_COLUMNS + catalogFrom()
                + " AND t.id = ? ORDER BY t.created_at DESC, t.id DESC LIMIT 1";
        return jdbc.query(sql, this::mapTemplate, templateId).stream().findFirst();
    }

    /** 取指定版本元信息，仅限 {@code published}。 */
    @Override
    public Optional<Template> findVersionById(String templateId, String versionId) {
        String sql = "SELECT " + VISIBLE_COLUMNS + catalogFrom()
                + " AND t.id = ? AND v.id = ? AND v.status = 'published' LIMIT 1";
        return jdbc.query(sql, this::mapTemplate, templateId, versionId).stream().findFirst();
    }

    /** 取模板最新发布版本（版本号最大的 {@code published}）作为克隆来源。 */
    @Override
    public Optional<TemplateCloneSource> findCloneSource(String templateId) {
        String sql = "SELECT t.id, t.name, t.author_id, t.created_at, v.id AS template_version_id, v.version_no, v.status, "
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

    /** 取指定发布版本作为克隆来源。 */
    @Override
    public Optional<TemplateCloneSource> findCloneSource(String templateId, String versionId) {
        String sql = "SELECT t.id, t.name, t.author_id, t.created_at, v.id AS template_version_id, v.version_no, v.status, "
                + "v.language, v.sdk_type, v.minimum_sdk_version, v.risk_level, v.code_hash, "
                + "v.parameter_schema, v.code, v.clone_price_points FROM templates t JOIN template_versions v ON v.template_id = t.id "
                + "WHERE t.id = ? AND v.id = ? AND v.status = 'published' LIMIT 1";
        return jdbc.query(sql, (rs, rowNum) -> new TemplateCloneSource(
                rs.getString("template_version_id"), mapTemplate(rs, rowNum), rs.getString("code"),
                rs.getString("author_id"), rs.getBigDecimal("clone_price_points")), templateId, versionId)
                .stream().findFirst();
    }

    /**
     * 目录主体：每个模板只取版本号最大的可见版本（published/offline）。
     * 列表、详情与汇总都从这里出发，保证口径一致。
     */
    private String catalogFrom() {
        return "FROM templates t JOIN template_versions v ON v.template_id = t.id "
                + "WHERE v.status IN ('published', 'offline') "
                + "AND v.version_no = (SELECT MAX(v2.version_no) FROM template_versions v2 "
                + "WHERE v2.template_id = t.id AND v2.status IN ('published', 'offline'))";
    }

    /** 把可选的名称/风险/状态过滤条件拼成 SQL 片段与参数，列表与汇总共用。 */
    private FilterClause filterClause(String query, String riskLevel, String status) {
        StringBuilder sql = new StringBuilder();
        List<Object> args = new ArrayList<>();
        if (query != null && !query.isBlank()) {
            sql.append(" AND LOWER(t.name) LIKE LOWER(?)");
            args.add("%" + query.trim() + "%");
        }
        if (riskLevel != null && !riskLevel.isBlank()) {
            sql.append(" AND v.risk_level = ?");
            args.add(riskLevel.trim());
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND v.status = ?");
            args.add(status.trim());
        }
        return new FilterClause(sql.toString(), args);
    }

    /** 行映射：版本号转字符串，状态把 offline 透出、其余归为 published。 */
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
                readSchema(rs.getString("parameter_schema")),
                rs.getString("template_version_id"),
                rs.getObject("created_at", java.time.OffsetDateTime.class));
    }

    /** 解析参数 Schema；空值返回空表，损坏视为数据异常。 */
    private Map<String, Object> readSchema(String value) {
        try {
            if (value == null || value.isBlank()) return Map.of();
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("模板参数 Schema 损坏", exception);
        }
    }

    /** 过滤片段与对应参数。 */
    private record FilterClause(String sql, List<Object> args) { }
}
