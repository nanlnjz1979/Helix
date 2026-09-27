package com.helix.quant.entitlement;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class JdbcEntitlementQueryService implements EntitlementQueryService {
    private static final String CATEGORY_SQL = """
            SELECT mc.code, mc.name, p.version_no, p.role_set, p.entitlement_definition, p.pricing_definition
            FROM user_member_categories umc
            JOIN member_categories mc ON mc.id = umc.category_id AND mc.status = 'active'
            JOIN member_category_policy_versions p ON p.id = mc.policy_version_id
            WHERE umc.user_id = ? AND umc.effective_at <= CURRENT_TIMESTAMP
              AND (umc.expires_at IS NULL OR umc.expires_at > CURRENT_TIMESTAMP)
            ORDER BY umc.assigned_at DESC
            LIMIT 1
            """;
    private static final String POINTS_SQL = """
            SELECT id, currency_code, available_balance, held_balance, expired_balance
            FROM points_accounts WHERE user_id = ?
            """;
    private static final String OVERRIDES_SQL = """
            SELECT scope, override_definition, starts_at, expires_at
            FROM user_entitlement_overrides
            WHERE user_id = ? AND starts_at <= CURRENT_TIMESTAMP
              AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)
            ORDER BY starts_at ASC, created_at ASC
            """;

    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    @Autowired
    public JdbcEntitlementQueryService(JdbcOperations jdbc) {
        this(jdbc, new ObjectMapper());
    }

    public JdbcEntitlementQueryService(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public EntitlementSummary getEntitlements(String userId) {
        List<EntitlementSummary> rows = safeList(jdbc.query(CATEGORY_SQL, (rs, rowNum) -> new EntitlementSummary(
                rs.getString("code"),
                rs.getString("name"),
                rs.getInt("version_no"),
                readRoleSet(rs.getString("role_set")),
                readMap(rs.getString("entitlement_definition")),
                readMap(rs.getString("pricing_definition")),
                List.of()), userId));
        EntitlementSummary base = rows.stream().findFirst().orElseGet(() -> new EntitlementSummary(
                null, null, 0, List.of(), Map.of(), Map.of(), List.of()));
        List<EntitlementOverrideSummary> overrides = safeList(jdbc.query(OVERRIDES_SQL, (rs, rowNum) ->
                new EntitlementOverrideSummary(
                        rs.getString("scope"),
                        readMap(rs.getString("override_definition")),
                        rs.getObject("starts_at", OffsetDateTime.class),
                        rs.getObject("expires_at", OffsetDateTime.class)), userId));
        return new EffectiveEntitlementCalculator().apply(base, overrides);
    }

    @Override
    public PointsAccountSummary getPointsAccount(String userId) {
        List<PointsAccountSummary> rows = safeList(jdbc.query(POINTS_SQL, (rs, rowNum) -> new PointsAccountSummary(
                rs.getString("id"),
                rs.getString("currency_code"),
                rs.getBigDecimal("available_balance"),
                rs.getBigDecimal("held_balance"),
                rs.getBigDecimal("expired_balance")), userId));
        return rows.stream().findFirst().orElseGet(() -> new PointsAccountSummary(
                "pts_" + userId, "POINT", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    private List<String> readRoleSet(String value) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private Map<String, Object> readMap(String value) {
        if (value == null || value.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
