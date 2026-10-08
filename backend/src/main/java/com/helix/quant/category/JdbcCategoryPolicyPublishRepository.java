package com.helix.quant.category;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import com.helix.quant.system.Ids;

/**
 * 人员类别策略发布的 JDBC 实现。
 *
 * <p>发布过程在单个事务内完成，并用 {@code SELECT ... FOR UPDATE} 对类别行与策略版本行加锁，
 * 防止并发发布产生竞态。写操作按顺序：插入发布记录 → 更新类别当前策略 → 置策略版本生效时间 →
 * 写审计日志；任一步失败整体回滚。</p>
 */
@Repository
public class JdbcCategoryPolicyPublishRepository implements CategoryPolicyPublishRepository {
    private final JdbcOperations jdbc;

    public JdbcCategoryPolicyPublishRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    // 按 (类别, 策略版本, 幂等键) 查已有发布记录，用于幂等回放。
    @Override
    public Optional<CategoryPolicyPublication> findByIdempotency(String categoryId, String policyVersionId,
                                                                 String idempotencyKey) {
        return jdbc.query("SELECT id, category_id, policy_version_id, previous_policy_version_id, actor_id, "
                        + "idempotency_key, reason, published_at FROM member_category_policy_publications "
                        + "WHERE category_id = ? AND policy_version_id = ? AND idempotency_key = ?",
                this::mapPublication, categoryId, policyVersionId, idempotencyKey).stream().findFirst();
    }

    /**
     * 执行发布：加锁校验类别与策略版本存在且归属一致，处理幂等回放，随后写发布记录、更新类别当前
     * 策略与生效时间，并记一条审计日志。
     *
     * @throws CategoryPolicyPublishException 类别不存在、策略版本不存在或不属于该类别
     */
    @Override
    @Transactional
    public CategoryPolicyPublication publish(String actorId, String categoryId, String policyVersionId,
                                             String idempotencyKey, String reason) {
        // 锁类别行，读取其当前策略版本与状态（作为审计的 before 值）。
        List<CategoryRow> categories = jdbc.query(
                "SELECT policy_version_id, status FROM member_categories WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> new CategoryRow(rs.getString("policy_version_id"), rs.getString("status")), categoryId);
        if (categories.isEmpty()) throw new CategoryPolicyPublishException("人员类别不存在或已删除");

        // 锁策略版本行，校验其归属该类别，防止跨类别误发。
        List<String> policyCategories = jdbc.query(
                "SELECT category_id FROM member_category_policy_versions WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getString("category_id"), policyVersionId);
        if (policyCategories.isEmpty()) throw new CategoryPolicyPublishException("策略版本不存在");
        if (!categoryId.equals(policyCategories.get(0))) {
            throw new CategoryPolicyPublishException("策略版本不属于当前人员类别");
        }

        // 加锁后再查幂等，避免并发下两次插入（事务内可见本事务已插入的行）。
        Optional<CategoryPolicyPublication> existing = findByIdempotency(categoryId, policyVersionId, idempotencyKey);
        if (existing.isPresent()) return existing.get().asReplay();

        String previousPolicyVersionId = categories.get(0).policyVersionId();
        String publicationId = Ids.generate("mcpp_");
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
                Ids.generate("audit_"), actorId, categoryId, reason,
                categories.get(0).status(), previousPolicyVersionId, policyVersionId);
        return new CategoryPolicyPublication(publicationId, categoryId, policyVersionId, previousPolicyVersionId,
                actorId, idempotencyKey, reason, "active", publishedAt, false);
    }

    // 结果行 → 发布记录（回放场景，replayed=false，由调用方经 asReplay 标记）。
    private CategoryPolicyPublication mapPublication(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new CategoryPolicyPublication(rs.getString("id"), rs.getString("category_id"),
                rs.getString("policy_version_id"), rs.getString("previous_policy_version_id"),
                rs.getString("actor_id"), rs.getString("idempotency_key"), rs.getString("reason"),
                "active", rs.getObject("published_at", OffsetDateTime.class), false);
    }

    // 类别行快照：当前生效策略版本与状态。
    private record CategoryRow(String policyVersionId, String status) { }
}
