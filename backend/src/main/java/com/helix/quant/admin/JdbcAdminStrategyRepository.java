package com.helix.quant.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link AdminStrategyRepository} 的 JDBC 实现。
 *
 * <p>关键口径：只读未软删除策略（{@code s.deleted_at IS NULL}）；归属人显示名沿用
 * {@code COALESCE(NULLIF(btrim(username),''), email)}；最近回测指标用 LATERAL 子查询取**最近一次成功回测**
 * 的指标，与 {@code JdbcStrategyRepository.findByOwner} 口径一致；分类用第二条查询按策略 id 聚合，
 * 避免 JOIN 多对多把主查询行数撑爆。</p>
 */
@Repository
public class JdbcAdminStrategyRepository implements AdminStrategyRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcAdminStrategyRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public AdminStrategyPage findPage(AdminStrategyQuery query) {
        StringBuilder where = new StringBuilder(" WHERE s.deleted_at IS NULL");
        List<Object> filterArgs = new ArrayList<>();
        if (query.q() != null) {
            where.append(" AND LOWER(s.name) LIKE LOWER(?)");
            filterArgs.add("%" + query.q() + "%");
        }
        if (query.status() != null) {
            where.append(" AND s.status = ?");
            filterArgs.add(query.status());
        }
        if (query.categoryId() != null) {
            if (query.includeDescendants()) {
                // 含子分类：先递归取该分类整棵子树的 id，再按 IN 匹配（分类树很小，避免把递归写进主查询）。
                List<String> subtreeIds = categorySubtreeIds(query.categoryId());
                if (subtreeIds.isEmpty()) {
                    // 分类不存在：不匹配任何策略，也避免拼出空的 IN ()。
                    where.append(" AND FALSE");
                } else {
                    String placeholders = String.join(", ", Collections.nCopies(subtreeIds.size(), "?"));
                    where.append(" AND EXISTS (SELECT 1 FROM strategy_category_assignments a "
                            + "WHERE a.strategy_id = s.id AND a.category_id IN (" + placeholders + "))");
                    filterArgs.addAll(subtreeIds);
                }
            } else {
                where.append(" AND EXISTS (SELECT 1 FROM strategy_category_assignments a "
                        + "WHERE a.strategy_id = s.id AND a.category_id = ?)");
                filterArgs.add(query.categoryId());
            }
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM strategies s" + where, Long.class, filterArgs.toArray());

        List<Object> pageArgs = new ArrayList<>(filterArgs);
        pageArgs.add(query.pageSize());
        pageArgs.add((query.page() - 1) * query.pageSize());
        List<AdminStrategySummary> rows = jdbc.query(
                "SELECT s.id, s.name, s.owner_id, "
                        + "COALESCE(NULLIF(btrim(u.username), ''), u.email) AS owner_name, "
                        + "s.status, s.created_at, s.updated_at, s.current_version_id, "
                        + "latest.last_total_return, latest.last_max_drawdown, latest.last_annualized_return, "
                        + "latest.last_backtest_at "
                        + "FROM strategies s LEFT JOIN users u ON u.id = s.owner_id LEFT JOIN LATERAL ("
                        + "SELECT (res.summary_json ->> 'totalReturn')::double precision AS last_total_return, "
                        + "(res.summary_json ->> 'maxDrawdown')::double precision AS last_max_drawdown, "
                        + "(res.summary_json ->> 'annualizedReturn')::double precision AS last_annualized_return, "
                        + "r.created_at AS last_backtest_at "
                        + "FROM backtest_runs r "
                        + "JOIN strategy_versions v ON v.id = r.strategy_version_id "
                        + "JOIN backtest_results res ON res.run_id = r.run_id AND res.status = 'succeeded' "
                        // 归属过滤：只认策略创建者本人发起的回测（与 JdbcStrategyRepository.findByOwner 一致），
                        // 否则 published 版本被他人回测后，其指标会算到该策略名下。
                        + "WHERE v.strategy_id = s.id AND r.owner_id = s.owner_id AND r.status = 'succeeded' "
                        + "ORDER BY r.created_at DESC LIMIT 1) latest ON true"
                        + where
                        + " ORDER BY s.updated_at DESC, s.id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> mapSummary(rs), pageArgs.toArray());

        Map<String, List<AdminStrategyCategoryRef>> categories = categoriesFor(
                rows.stream().map(AdminStrategySummary::id).toList());
        List<AdminStrategySummary> items = rows.stream()
                .map(row -> new AdminStrategySummary(row.id(), row.name(), row.ownerId(), row.ownerName(),
                        row.status(), row.createdAt(), row.updatedAt(), row.currentVersionId(),
                        categories.getOrDefault(row.id(), List.of()),
                        row.lastTotalReturn(), row.lastMaxDrawdown(), row.lastAnnualizedReturn(), row.lastBacktestAt()))
                .toList();
        return new AdminStrategyPage(items, total == null ? 0 : total, query.page(), query.pageSize());
    }

    @Override
    public Optional<AdminStrategyDetail> findById(String strategyId) {
        List<AdminStrategyDetail> rows = jdbc.query(
                "SELECT s.id, s.name, s.description, s.owner_id, "
                        + "COALESCE(NULLIF(btrim(u.username), ''), u.email) AS owner_name, "
                        + "s.status, s.strategy_type, s.created_at, s.updated_at, "
                        + "v.id AS version_id, v.version_no, v.code, v.parameter_schema, v.code_hash, "
                        + "v.created_at AS version_created_at "
                        + "FROM strategies s LEFT JOIN users u ON u.id = s.owner_id "
                        + "LEFT JOIN strategy_versions v ON v.id = s.current_version_id "
                        + "WHERE s.id = ? AND s.deleted_at IS NULL",
                (rs, rowNum) -> mapDetail(rs), strategyId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        AdminStrategyDetail row = rows.get(0);
        return Optional.of(new AdminStrategyDetail(row.id(), row.name(), row.description(), row.ownerId(),
                row.ownerName(), row.status(), row.strategyType(), row.createdAt(), row.updatedAt(),
                categoriesFor(List.of(strategyId)).getOrDefault(strategyId, List.of()), row.currentVersion()));
    }

    private AdminStrategySummary mapSummary(ResultSet rs) throws SQLException {
        return new AdminStrategySummary(rs.getString("id"), rs.getString("name"), rs.getString("owner_id"),
                rs.getString("owner_name"), rs.getString("status"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class),
                rs.getString("current_version_id"), List.of(),
                nullableDouble(rs, "last_total_return"), nullableDouble(rs, "last_max_drawdown"),
                nullableDouble(rs, "last_annualized_return"),
                rs.getObject("last_backtest_at", OffsetDateTime.class));
    }

    private AdminStrategyDetail mapDetail(ResultSet rs) throws SQLException {
        String versionId = rs.getString("version_id");
        AdminStrategyDetail.CurrentVersion current = versionId == null ? null
                : new AdminStrategyDetail.CurrentVersion(versionId, rs.getInt("version_no"), rs.getString("code"),
                parameters(rs.getString("parameter_schema")), rs.getString("code_hash"),
                rs.getObject("version_created_at", OffsetDateTime.class));
        return new AdminStrategyDetail(rs.getString("id"), rs.getString("name"), rs.getString("description"),
                rs.getString("owner_id"), rs.getString("owner_name"), rs.getString("status"),
                rs.getString("strategy_type"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class), List.of(), current);
    }

    /** 该分类自身 + 全部后代的 id（递归向下）；分类不存在时返回空列表。 */
    private List<String> categorySubtreeIds(String categoryId) {
        return jdbc.queryForList(
                "WITH RECURSIVE subtree AS ("
                        + "SELECT id FROM strategy_categories WHERE id = ? "
                        + "UNION ALL "
                        + "SELECT c.id FROM strategy_categories c JOIN subtree s ON c.parent_id = s.id"
                        + ") SELECT id FROM subtree",
                String.class, categoryId);
    }

    /** 按策略 id 批量取直接归属的分类；用第二条查询聚合，避免主查询因多对多 JOIN 产生重复行。 */
    private Map<String, List<AdminStrategyCategoryRef>> categoriesFor(List<String> strategyIds) {
        if (strategyIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(", ", Collections.nCopies(strategyIds.size(), "?"));
        Map<String, List<AdminStrategyCategoryRef>> result = new LinkedHashMap<>();
        // 显式转成 RowCallbackHandler：单参 lambda 在 ResultSetExtractor / RowCallbackHandler 之间有歧义。
        jdbc.query("SELECT a.strategy_id, c.id, c.name FROM strategy_category_assignments a "
                        + "JOIN strategy_categories c ON c.id = a.category_id "
                        + "WHERE a.strategy_id IN (" + placeholders + ") ORDER BY c.name",
                (RowCallbackHandler) rs -> result.computeIfAbsent(rs.getString("strategy_id"), key -> new ArrayList<>())
                        .add(new AdminStrategyCategoryRef(rs.getString("id"), rs.getString("name"))),
                strategyIds.toArray());
        return result;
    }

    private Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private Map<String, Object> parameters(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (Exception exception) {
            return Map.of();
        }
    }
}
