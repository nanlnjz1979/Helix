package com.helix.quant.entitlement;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.helix.quant.system.Ids;

/**
 * {@link AdminPointsPricingRepository} 的 JDBC 实现。
 *
 * <p>计费规则以 JSON 形式存于 {@code member_category_policy_versions.pricing_definition}。
 * 创建草稿在同一事务内完成：先对类别行 FOR UPDATE 锁定并取出当前策略的角色/权益定义作为继承模板，
 * 再按幂等键查重（命中即回放），随后自增 version_no 插入草稿，最后写审计日志。
 * 审计同时记录前/后镜像，保证规则变更可追溯。</p>
 */
@Repository
public class JdbcAdminPointsPricingRepository implements AdminPointsPricingRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    @Autowired
    public JdbcAdminPointsPricingRepository(JdbcOperations jdbc) {
        this(jdbc, new ObjectMapper());
    }

    JdbcAdminPointsPricingRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<AdminPointsPricingSummary> findAll() {
        // 只列未禁用类别，按编码排序保证输出稳定
        return jdbc.query("SELECT id, code, name FROM member_categories WHERE status <> 'disabled' "
                        + "ORDER BY code",
                (rs, rowNum) -> summary(rs.getString("id"), rs.getString("code"), rs.getString("name")));
    }

    @Override
    public AdminPointsPricingSummary find(String categoryId) {
        try {
            // 查询不限制 status，允许查看被禁用类别的既有配置
            return jdbc.queryForObject("SELECT id, code, name FROM member_categories WHERE id = ?",
                    (rs, rowNum) -> summary(rs.getString("id"), rs.getString("code"), rs.getString("name")), categoryId);
        } catch (EmptyResultDataAccessException exception) {
            throw new AdminPointsPricingException("人员类别不存在");
        }
    }

    @Override
    public Optional<AdminPointsPricingVersion> findByIdempotency(String categoryId, String idempotencyKey) {
        // 幂等键唯一约束保证同一类别下同一 key 至多一条记录
        return jdbc.query("SELECT id, category_id, version_no, pricing_definition::text, effective_at, created_at "
                        + "FROM member_category_policy_versions "
                        + "WHERE category_id = ? AND creation_idempotency_key = ?",
                (rs, rowNum) -> mapVersion(rs, "draft", false), categoryId, idempotencyKey)
                .stream().findFirst();
    }

    @Override
    @Transactional
    public AdminPointsPricingVersion createDraft(String actorId, String categoryId, String idempotencyKey,
                                                 String reason, AdminPointsPricingRule rule) {
        // 锁定类别行并继承其当前策略的角色集与权益定义；FOR UPDATE 串行化同类别并发建草稿
        List<PolicySeed> policies = jdbc.query("SELECT mc.policy_version_id, p.role_set::text, "
                        + "p.entitlement_definition::text "
                        + "FROM member_categories mc "
                        + "JOIN member_category_policy_versions p ON p.id = mc.policy_version_id "
                        + "WHERE mc.id = ? AND mc.status <> 'disabled' FOR UPDATE",
                (rs, rowNum) -> new PolicySeed(rs.getString("policy_version_id"),
                        rs.getString("role_set"), rs.getString("entitlement_definition")), categoryId);
        if (policies.isEmpty()) throw new AdminPointsPricingException("人员类别不存在或没有当前策略");

        Optional<AdminPointsPricingVersion> existing = findByIdempotency(categoryId, idempotencyKey);
        if (existing.isPresent()) return existing.get().asReplay();

        Integer nextVersion = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) + 1 FROM member_category_policy_versions WHERE category_id = ?",
                Integer.class, categoryId);
        int versionNo = nextVersion == null ? 1 : nextVersion;
        String id = Ids.generate("mcpv_");
        OffsetDateTime createdAt = OffsetDateTime.now();
        String pricingJson = writePricing(rule);
        int inserted = jdbc.update("INSERT INTO member_category_policy_versions "
                        + "(id, category_id, version_no, role_set, entitlement_definition, pricing_definition, "
                        + "created_by, creation_reason, creation_idempotency_key) "
                        + "VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?)",
                id, categoryId, versionNo, policies.get(0).roleSet(), policies.get(0).entitlementDefinition(),
                pricingJson, actorId, reason, idempotencyKey);
        if (inserted != 1) throw new IllegalStateException("积分计费规则草稿写入失败");

        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, before_json, after_json) "
                        + "VALUES (?, ?, 'POINTS_PRICING_DRAFT_CREATE', 'member_category_policy', ?, ?, 'SUCCESS', "
                        + "jsonb_build_object('policyVersionId', ?), "
                        + "jsonb_build_object('policyVersionId', ?, 'versionNo', ?, 'pricing', ?::jsonb))",
                Ids.generate("audit_"), actorId, id, reason, policies.get(0).policyVersionId(),
                id, versionNo, pricingJson);
        // 草稿 effective_at 为空，标识尚未发布
        return new AdminPointsPricingVersion(id, categoryId, versionNo, "draft", rule, createdAt, null, false);
    }

    /** 组装类别概要：当前生效版本 + 最多 10 个未发布草稿 + 最多 20 条版本历史（均按版本号倒序）。 */
    private AdminPointsPricingSummary summary(String categoryId, String categoryCode, String categoryName) {
        AdminPointsPricingVersion current = jdbc.query("SELECT p.id, p.category_id, p.version_no, "
                        + "p.pricing_definition::text, p.effective_at, p.created_at "
                        + "FROM member_categories mc JOIN member_category_policy_versions p "
                        + "ON p.id = mc.policy_version_id WHERE mc.id = ?",
                (rs, rowNum) -> mapVersion(rs, "published", false), categoryId).stream().findFirst().orElse(null);
        List<AdminPointsPricingVersion> drafts = jdbc.query("SELECT p.id, p.category_id, p.version_no, "
                        + "p.pricing_definition::text, p.effective_at, p.created_at "
                        + "FROM member_categories mc JOIN member_category_policy_versions p "
                        + "ON p.category_id = mc.id AND p.id <> mc.policy_version_id "
                        + "WHERE mc.id = ? AND p.effective_at IS NULL ORDER BY p.version_no DESC LIMIT 10",
                (rs, rowNum) -> mapVersion(rs, "draft", false), categoryId);
        // 版本历史含已发布过的旧版本（current 只是其中一个），供后台回滚到任意历史版本
        List<AdminPointsPricingVersion> history = jdbc.query(
                "SELECT p.id, p.category_id, p.version_no, p.pricing_definition::text, p.effective_at, p.created_at "
                        + "FROM member_category_policy_versions p WHERE p.category_id = ? "
                        + "ORDER BY p.version_no DESC LIMIT 20",
                (rs, rowNum) -> mapVersion(rs,
                        rs.getObject("effective_at", OffsetDateTime.class) == null ? "draft" : "published", false),
                categoryId);
        return new AdminPointsPricingSummary(categoryId, categoryCode, categoryName, current, drafts, history);
    }

    /** 将结果行映射为版本对象；status 由调用场景指定（current/draft）。 */
    private AdminPointsPricingVersion mapVersion(java.sql.ResultSet rs, String status, boolean replayed)
            throws java.sql.SQLException {
        return new AdminPointsPricingVersion(rs.getString("id"), rs.getString("category_id"),
                rs.getInt("version_no"), status, readPricing(rs.getString("pricing_definition")),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("effective_at", OffsetDateTime.class), replayed);
    }

    /** 解析 pricing_definition JSON；缺失或非法时抛异常（空串按空规则处理）。 */
    private AdminPointsPricingRule readPricing(String json) {
        try {
            Map<String, Object> values = objectMapper.readValue(json == null ? "{}" : json,
                    new TypeReference<>() { });
            return new AdminPointsPricingRule(decimal(values.get("basePoints")),
                    decimal(values.get("perDateDayPoints")), decimal(values.get("perMillionCapitalPoints")),
                    decimal(values.get("minimumPoints")), positiveInt(values.get("quoteTtlSeconds"), 300));
        } catch (Exception exception) {
            throw new AdminPointsPricingException("积分计费规则格式无效");
        }
    }

    /** 解析金额为 4 位小数的 BigDecimal；null 视为 0。 */
    private BigDecimal decimal(Object value) {
        if (value == null) return BigDecimal.ZERO.setScale(4);
        return new BigDecimal(String.valueOf(value)).setScale(4);
    }

    /** 解析正整数，非正数或不可解析时返回 fallback。 */
    private int positiveInt(Object value, int fallback) {
        if (value instanceof Number number && number.intValue() > 0) return number.intValue();
        try {
            int parsed = Integer.parseInt(String.valueOf(value));
            return parsed > 0 ? parsed : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    /** 将规则序列化为定价 JSON；使用 LinkedHashMap 保持字段顺序稳定。 */
    private String writePricing(AdminPointsPricingRule rule) {
        try {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("basePoints", rule.basePoints());
            values.put("perDateDayPoints", rule.perDateDayPoints());
            values.put("perMillionCapitalPoints", rule.perMillionCapitalPoints());
            values.put("minimumPoints", rule.minimumPoints());
            values.put("quoteTtlSeconds", rule.quoteTtlSeconds());
            return objectMapper.writeValueAsString(values);
        } catch (Exception exception) {
            throw new IllegalStateException("积分计费规则序列化失败", exception);
        }
    }

    /** 建草稿时从类别当前策略继承的角色集与权益定义（JSON 文本）。 */
    private record PolicySeed(String policyVersionId, String roleSet, String entitlementDefinition) { }
}
