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
import java.util.UUID;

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
        return jdbc.query("SELECT id, code, name FROM member_categories WHERE status <> 'disabled' "
                        + "ORDER BY code",
                (rs, rowNum) -> summary(rs.getString("id"), rs.getString("code"), rs.getString("name")));
    }

    @Override
    public AdminPointsPricingSummary find(String categoryId) {
        try {
            return jdbc.queryForObject("SELECT id, code, name FROM member_categories WHERE id = ?",
                    (rs, rowNum) -> summary(rs.getString("id"), rs.getString("code"), rs.getString("name")), categoryId);
        } catch (EmptyResultDataAccessException exception) {
            throw new AdminPointsPricingException("人员类别不存在");
        }
    }

    @Override
    public Optional<AdminPointsPricingVersion> findByIdempotency(String categoryId, String idempotencyKey) {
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
        String id = "mcpv_" + UUID.randomUUID();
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
                "audit_" + UUID.randomUUID(), actorId, id, reason, policies.get(0).policyVersionId(),
                id, versionNo, pricingJson);
        return new AdminPointsPricingVersion(id, categoryId, versionNo, "draft", rule, createdAt, null, false);
    }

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
        return new AdminPointsPricingSummary(categoryId, categoryCode, categoryName, current, drafts);
    }

    private AdminPointsPricingVersion mapVersion(java.sql.ResultSet rs, String status, boolean replayed)
            throws java.sql.SQLException {
        return new AdminPointsPricingVersion(rs.getString("id"), rs.getString("category_id"),
                rs.getInt("version_no"), status, readPricing(rs.getString("pricing_definition")),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("effective_at", OffsetDateTime.class), replayed);
    }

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

    private BigDecimal decimal(Object value) {
        if (value == null) return BigDecimal.ZERO.setScale(4);
        return new BigDecimal(String.valueOf(value)).setScale(4);
    }

    private int positiveInt(Object value, int fallback) {
        if (value instanceof Number number && number.intValue() > 0) return number.intValue();
        try {
            int parsed = Integer.parseInt(String.valueOf(value));
            return parsed > 0 ? parsed : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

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

    private record PolicySeed(String policyVersionId, String roleSet, String entitlementDefinition) { }
}
