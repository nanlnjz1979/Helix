package com.helix.quant.category;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCategoryPolicyPublishRepository implements CategoryPolicyPublishRepository {
    private final JdbcOperations jdbc;

    public JdbcCategoryPolicyPublishRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<CategoryPolicyPublication> findByIdempotency(String categoryId, String policyVersionId,
                                                                 String idempotencyKey) {
        return jdbc.query("SELECT id, category_id, policy_version_id, previous_policy_version_id, actor_id, "
                        + "idempotency_key, reason, published_at FROM member_category_policy_publications "
                        + "WHERE category_id = ? AND policy_version_id = ? AND idempotency_key = ?",
                this::mapPublication, categoryId, policyVersionId, idempotencyKey).stream().findFirst();
    }

    @Override
    @Transactional
    public CategoryPolicyPublication publish(String actorId, String categoryId, String policyVersionId,
                                             String idempotencyKey, String reason) {
        List<CategoryRow> categories = jdbc.query(
                "SELECT policy_version_id, status FROM member_categories WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> new CategoryRow(rs.getString("policy_version_id"), rs.getString("status")), categoryId);
        if (categories.isEmpty()) throw new CategoryPolicyPublishException("人员类别不存在或已删除");

        List<String> policyCategories = jdbc.query(
                "SELECT category_id FROM member_category_policy_versions WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getString("category_id"), policyVersionId);
        if (policyCategories.isEmpty()) throw new CategoryPolicyPublishException("策略版本不存在");
        if (!categoryId.equals(policyCategories.get(0))) {
            throw new CategoryPolicyPublishException("策略版本不属于当前人员类别");
        }

        Optional<CategoryPolicyPublication> existing = findByIdempotency(categoryId, policyVersionId, idempotencyKey);
        if (existing.isPresent()) return existing.get().asReplay();

        String previousPolicyVersionId = categories.get(0).policyVersionId();
        String publicationId = "mcpp_" + UUID.randomUUID();
        OffsetDateTime publishedAt = OffsetDateTime.now();
        int inserted = jdbc.update("INSERT INTO member_category_policy_publications "
                        + "(id, category_id, policy_version_id, previous_policy_version_id, actor_id, "
                        + "idempotency_key, reason, published_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                publicationId, categoryId, policyVersionId, previousPolicyVersionId, actorId,
                idempotencyKey, reason, publishedAt);
        if (inserted != 1) throw new IllegalStateException("类别策略发布记录写入失败");

        jdbc.update("UPDATE member_categories SET policy_version_id = ?, status = 'active' WHERE id = ?",
                policyVersionId, categoryId);
        jdbc.update("UPDATE member_category_policy_versions SET effective_at = CURRENT_TIMESTAMP WHERE id = ?",
                policyVersionId);
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, "
                        + "before_json, after_json) VALUES (?, ?, 'CATEGORY_POLICY_PUBLISH', 'member_category', ?, ?, "
                        + "'SUCCESS', jsonb_build_object('status', ?, 'policyVersionId', ?), "
                        + "jsonb_build_object('status', 'active', 'policyVersionId', ?))",
                "audit_" + UUID.randomUUID(), actorId, categoryId, reason,
                categories.get(0).status(), previousPolicyVersionId, policyVersionId);
        return new CategoryPolicyPublication(publicationId, categoryId, policyVersionId, previousPolicyVersionId,
                actorId, idempotencyKey, reason, "active", publishedAt, false);
    }

    private CategoryPolicyPublication mapPublication(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new CategoryPolicyPublication(rs.getString("id"), rs.getString("category_id"),
                rs.getString("policy_version_id"), rs.getString("previous_policy_version_id"),
                rs.getString("actor_id"), rs.getString("idempotency_key"), rs.getString("reason"),
                "active", rs.getObject("published_at", OffsetDateTime.class), false);
    }

    private record CategoryRow(String policyVersionId, String status) { }
}
