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

/**
 * {@link EntitlementQueryService} 的 JDBC 实现。
 *
 * <p>有效权益 = 类别当前策略（生效期内的最新一条 user_member_categories）经
 * {@link EffectiveEntitlementCalculator} 合并当前生效的用户覆盖项。策略与覆盖定义均以 JSON 文本存储，
 * 解析失败时按空值降级（不抛异常），保证权益查询在脏数据下仍可用。</p>
 */
@Service
public class JdbcEntitlementQueryService implements EntitlementQueryService {
    // 取用户当前生效的类别策略（按分配时间倒序取最新一条）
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
    // 积分账户余额
    private static final String POINTS_SQL = """
            SELECT id, currency_code, available_balance, held_balance, expired_balance
            FROM points_accounts WHERE user_id = ?
            """;
    // 当前生效的用户级覆盖项，按生效时间与创建时间升序，保证合并顺序稳定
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
        // 无类别记录时用空权益兜底，仍继续合并覆盖项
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
        // 账户不存在时返回零余额占位，避免调用方处理 null
        List<PointsAccountSummary> rows = safeList(jdbc.query(POINTS_SQL, (rs, rowNum) -> new PointsAccountSummary(
                rs.getString("id"),
                rs.getString("currency_code"),
                rs.getBigDecimal("available_balance"),
                rs.getBigDecimal("held_balance"),
                rs.getBigDecimal("expired_balance")), userId));
        return rows.stream().findFirst().orElseGet(() -> new PointsAccountSummary(
                "pts_" + userId, "POINT", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    /** 解析 role_set JSON 为字符串列表；空值或解析失败返回空列表。 */
    private List<String> readRoleSet(String value) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /** 解析 JSON 对象为 Map；空值或解析失败返回空 Map（脏数据降级）。 */
    private Map<String, Object> readMap(String value) {
        if (value == null || value.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    /** null 列表归一为空列表。 */
    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
