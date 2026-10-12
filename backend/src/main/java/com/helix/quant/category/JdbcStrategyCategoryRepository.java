package com.helix.quant.category;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 策略分类的 JDBC 实现。SQL 只做单表/联表读取，业务规则在服务层。 */
@Repository
public class JdbcStrategyCategoryRepository implements StrategyCategoryRepository {
    /**
     * 列表与详情共用的投影：父类别名、标签数组、直接关联策略数。
     *
     * <p>策略数只统计<b>未软删除</b>的策略，必须与 {@link #findStrategiesInCategory} 的口径一致——
     * 否则列表上写着「5」，点进去只看到 4 条。</p>
     */
    private static final String SELECT_COLUMNS =
            "SELECT c.id, c.name, c.description, c.parent_id, p.name AS parent_name, "
                    + "c.visibility, c.sort_order, c.created_at, c.updated_at, "
                    + "COALESCE(t.tags, ARRAY[]::text[]) AS tags, COALESCE(a.cnt, 0) AS strategy_count "
                    + "FROM strategy_categories c "
                    + "LEFT JOIN strategy_categories p ON p.id = c.parent_id "
                    + "LEFT JOIN (SELECT category_id, array_agg(tag ORDER BY tag) AS tags "
                    + "           FROM strategy_category_tags GROUP BY category_id) t ON t.category_id = c.id "
                    + "LEFT JOIN (SELECT a.category_id, COUNT(*) AS cnt "
                    + "           FROM strategy_category_assignments a "
                    + "           JOIN strategies s ON s.id = a.strategy_id AND s.deleted_at IS NULL "
                    + "           GROUP BY a.category_id) a ON a.category_id = c.id ";

    /** 策略选择项共用的投影：归属人显示名（用户名优先，回退邮箱）。 */
    private static final String STRATEGY_COLUMNS =
            "SELECT s.id, s.name, s.status, s.strategy_type, "
                    + "COALESCE(NULLIF(btrim(u.username), ''), u.email) AS owner_name "
                    + "FROM strategies s LEFT JOIN users u ON u.id = s.owner_id ";

    private final JdbcOperations jdbc;

    public JdbcStrategyCategoryRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<StrategyCategory> findAll() {
        List<StrategyCategory> rows = jdbc.query(
                SELECT_COLUMNS + "ORDER BY c.sort_order, c.name, c.id", this::mapCategory);
        return rows == null ? List.of() : rows;
    }

    @Override
    public Optional<StrategyCategory> findById(String id) {
        List<StrategyCategory> rows = jdbc.query(SELECT_COLUMNS + "WHERE c.id = ?", this::mapCategory, id);
        return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public List<String> findSelfAndAncestorIds(String id) {
        List<String> ids = jdbc.query(
                "WITH RECURSIVE chain AS ("
                        + "  SELECT id, parent_id FROM strategy_categories WHERE id = ?"
                        + "  UNION ALL"
                        + "  SELECT c.id, c.parent_id FROM strategy_categories c JOIN chain ON c.id = chain.parent_id"
                        + ") SELECT id FROM chain",
                (rs, row) -> rs.getString("id"), id);
        return ids == null ? List.of() : ids;
    }

    @Override
    public boolean existsSiblingName(String parentId, String name, String excludeId) {
        Number count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM strategy_categories "
                        + "WHERE LOWER(name) = LOWER(?) AND COALESCE(parent_id, '') = COALESCE(?, '') AND id <> ?",
                Number.class, name, parentId, excludeId == null ? "" : excludeId);
        return count != null && count.longValue() > 0;
    }

    @Override
    public long countChildren(String id) {
        Number count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM strategy_categories WHERE parent_id = ?", Number.class, id);
        return count == null ? 0L : count.longValue();
    }

    @Override
    public List<String> findTags() {
        List<String> tags = jdbc.query(
                "SELECT DISTINCT tag FROM strategy_category_tags ORDER BY tag", (rs, row) -> rs.getString("tag"));
        return tags == null ? List.of() : tags;
    }

    @Override
    public List<StrategyOption> searchStrategies(String query, int limit) {
        boolean filtered = query != null && !query.isBlank();
        String sql = STRATEGY_COLUMNS
                + "WHERE s.deleted_at IS NULL "
                + (filtered ? "AND LOWER(s.name) LIKE LOWER(?) " : "")
                + "ORDER BY s.updated_at DESC, s.id LIMIT ?";
        List<StrategyOption> rows = filtered
                ? jdbc.query(sql, this::mapStrategy, "%" + query.trim() + "%", limit)
                : jdbc.query(sql, this::mapStrategy, limit);
        return rows == null ? List.of() : rows;
    }

    @Override
    public List<StrategyOption> findStrategiesInCategory(String categoryId) {
        List<StrategyOption> rows = jdbc.query(
                "SELECT s.id, s.name, s.status, s.strategy_type, "
                        + "COALESCE(NULLIF(btrim(u.username), ''), u.email) AS owner_name "
                        + "FROM strategy_category_assignments a "
                        + "JOIN strategies s ON s.id = a.strategy_id "
                        + "LEFT JOIN users u ON u.id = s.owner_id "
                        + "WHERE a.category_id = ? AND s.deleted_at IS NULL "
                        + "ORDER BY s.updated_at DESC, s.id",
                this::mapStrategy, categoryId);
        return rows == null ? List.of() : rows;
    }

    @Override
    public void insert(String id, String name, String description, String parentId, String visibility, int sortOrder) {
        jdbc.update("INSERT INTO strategy_categories "
                        + "(id, name, description, parent_id, visibility, sort_order, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                id, name, description, parentId, visibility, sortOrder);
    }

    @Override
    public void update(String id, String name, String description, String parentId, String visibility, int sortOrder) {
        jdbc.update("UPDATE strategy_categories SET name = ?, description = ?, parent_id = ?, "
                        + "visibility = ?, sort_order = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                name, description, parentId, visibility, sortOrder, id);
    }

    @Override
    public void replaceTags(String categoryId, List<String> tags) {
        jdbc.update("DELETE FROM strategy_category_tags WHERE category_id = ?", categoryId);
        if (tags == null || tags.isEmpty()) {
            return;
        }
        List<Object[]> batch = new ArrayList<>();
        for (String tag : tags) {
            batch.add(new Object[]{categoryId, tag});
        }
        jdbc.batchUpdate("INSERT INTO strategy_category_tags (category_id, tag) VALUES (?, ?) "
                + "ON CONFLICT (category_id, tag) DO NOTHING", batch);
    }

    @Override
    public void delete(String id) {
        jdbc.update("DELETE FROM strategy_categories WHERE id = ?", id);
    }

    @Override
    public void assign(String categoryId, List<String> strategyIds, String actorId) {
        if (strategyIds == null || strategyIds.isEmpty()) {
            return;
        }
        List<Object[]> batch = new ArrayList<>();
        for (String strategyId : strategyIds) {
            batch.add(new Object[]{strategyId, categoryId, actorId});
        }
        jdbc.batchUpdate("INSERT INTO strategy_category_assignments "
                + "(strategy_id, category_id, assigned_by) VALUES (?, ?, ?) "
                + "ON CONFLICT (strategy_id, category_id) DO NOTHING", batch);
    }

    @Override
    public void unassign(String categoryId, String strategyId) {
        jdbc.update("DELETE FROM strategy_category_assignments WHERE category_id = ? AND strategy_id = ?",
                categoryId, strategyId);
    }

    @Override
    public long countCategories() {
        Number count = jdbc.queryForObject("SELECT COUNT(*) FROM strategy_categories", Number.class);
        return count == null ? 0L : count.longValue();
    }

    @Override
    public long countDistinctAssignedStrategies() {
        Number count = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT a.strategy_id) FROM strategy_category_assignments a "
                        + "JOIN strategies s ON s.id = a.strategy_id WHERE s.deleted_at IS NULL", Number.class);
        return count == null ? 0L : count.longValue();
    }

    @Override
    public long countAssignments() {
        Number count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM strategy_category_assignments a "
                        + "JOIN strategies s ON s.id = a.strategy_id WHERE s.deleted_at IS NULL", Number.class);
        return count == null ? 0L : count.longValue();
    }

    @Override
    public List<StrategyCategoryStatistics.Distribution> distribution() {
        List<StrategyCategoryStatistics.Distribution> rows = jdbc.query(
                "SELECT c.id, c.name, a.cnt AS strategy_count FROM strategy_categories c "
                        + "JOIN (SELECT a.category_id, COUNT(*) AS cnt FROM strategy_category_assignments a "
                        + "      JOIN strategies s ON s.id = a.strategy_id AND s.deleted_at IS NULL "
                        + "      GROUP BY a.category_id) a ON a.category_id = c.id "
                        + "ORDER BY a.cnt DESC, c.name",
                (rs, row) -> new StrategyCategoryStatistics.Distribution(
                        rs.getString("id"), rs.getString("name"), rs.getLong("strategy_count")));
        return rows == null ? List.of() : rows;
    }

    /** 行映射：标签是 Postgres 的 text[]，用 getArray 取，避免拼字符串再切分。 */
    private StrategyCategory mapCategory(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new StrategyCategory(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("parent_id"),
                rs.getString("parent_name"),
                rs.getString("visibility"),
                rs.getInt("sort_order"),
                readTags(rs.getArray("tags")),
                rs.getLong("strategy_count"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }

    private StrategyOption mapStrategy(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new StrategyOption(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("owner_name"),
                rs.getString("status"),
                rs.getString("strategy_type"));
    }

    /** text[] → List<String>；数组为空或缺失时返回空列表。 */
    private static List<String> readTags(Array array) throws java.sql.SQLException {
        if (array == null) {
            return List.of();
        }
        Object raw = array.getArray();
        if (!(raw instanceof Object[] values)) {
            return List.of();
        }
        List<String> tags = new ArrayList<>(values.length);
        for (Object value : values) {
            if (Objects.nonNull(value)) {
                tags.add(value.toString());
            }
        }
        return tags;
    }
}
