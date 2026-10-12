package com.helix.quant.template;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import com.helix.quant.system.Ids;

/**
 * 模板后台配置仓储的 JDBC 实现（PostgreSQL）。
 */
@Repository
public class JdbcTemplateAdminConfigurationRepository implements TemplateAdminConfigurationRepository {
    private final JdbcOperations jdbc;

    public JdbcTemplateAdminConfigurationRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /** 取版本号最大的 {@code published} 政策；无已发布政策时抛校验异常。 */
    @Override
    public TemplatePolicy currentPolicy() {
        return jdbc.query("SELECT version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status, effective_at "
                        + "FROM template_policy_versions WHERE status = 'published' ORDER BY version_no DESC LIMIT 1",
                (rs, rowNum) -> new TemplatePolicy(rs.getInt("version_no"), rs.getBigDecimal("publish_fee_points"),
                        rs.getBigDecimal("clone_price_min"), rs.getBigDecimal("clone_price_max"), rs.getInt("max_tag_count"),
                        rs.getInt("max_tag_length"), rs.getString("status"), rs.getObject("effective_at", OffsetDateTime.class).toInstant()))
                .stream().findFirst().orElseThrow(() -> new TemplateValidationException("模板发布政策尚未配置"));
    }

    /** 新建草稿政策，版本号取现有最大值 +1。 */
    @Override
    @Transactional
    public TemplatePolicy createPolicy(String actorId, TemplatePolicyRequest request) {
        TemplatePolicy policy = new TemplatePolicy(nextVersion(), request.publishFeePoints(), request.clonePriceMin(),
                request.clonePriceMax(), request.maxTagCount(), request.maxTagLength(), "draft", null);
        jdbc.update("INSERT INTO template_policy_versions "
                        + "(id, version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'draft')",
                Ids.generate("tpl_policy_"), policy.versionNo(), policy.publishFeePoints(),
                policy.clonePriceMin(), policy.clonePriceMax(), policy.maxTagCount(), policy.maxTagLength());
        return policy;
    }

    /** 发布草稿政策：仅当目标仍为 {@code draft} 时更新成功（影响行数须为 1）。 */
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

    /** 计算下一个政策版本号（现有最大值 +1，空表时为 1）。 */
    private int nextVersion() {
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(version_no), 0) + 1 FROM template_policy_versions", Integer.class);
        return next == null ? 1 : next;
    }
}
