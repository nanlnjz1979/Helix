package com.helix.quant.strategy;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import com.helix.quant.system.Ids;
import com.helix.quant.capability.ExecutionCapabilities;

/**
 * 策略仓储的 JDBC 实现（PostgreSQL）。
 *
 * <p>所有查询均以 {@code owner_id} 过滤以保证资源归属，并以 {@code deleted_at IS NULL} 排除软删除。
 * 创建/更新为事务操作；更新时通过 {@code SELECT ... FOR UPDATE} 串行化同一策略的并发更新，
 * 保证版本号按 {@code MAX(version_no)+1} 递增不重号。</p>
 */
@Repository
public class JdbcStrategyRepository implements StrategyRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    public JdbcStrategyRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** 列表查询：用 LATERAL 子查询取每个策略最近一次成功回测的指标、运行 ID 与结果口径。 */
    @Override
    public StrategyPage findByOwner(String ownerId, int pageSize) {
        // Keep the card metrics and result link tied to the same persisted successful run.
        List<StrategySummary> rows = jdbc.query(
                "SELECT s.id, s.name, s.description, s.status, s.current_version_id, s.strategy_type, s.updated_at, "
                        + "latest.last_total_return, latest.last_max_drawdown, latest.last_annualized_return, "
                        + "latest.last_successful_run_id, latest.last_backtest_at, "
                        + "latest.last_backtest_start_date, latest.last_backtest_end_date, "
                        + "latest.last_backtest_dataset_version, latest.last_backtest_strategy_version_no "
                        + "FROM strategies s LEFT JOIN LATERAL ("
                        + "SELECT (res.summary_json ->> 'totalReturn')::double precision AS last_total_return, "
                        + "(res.summary_json ->> 'maxDrawdown')::double precision AS last_max_drawdown, "
                        + "(res.summary_json ->> 'annualizedReturn')::double precision AS last_annualized_return, "
                        + "r.run_id AS last_successful_run_id, "
                        + "r.created_at AS last_backtest_at, "
                        + "NULLIF(r.request_json #>> '{dateRange,start}', '')::date AS last_backtest_start_date, "
                        + "NULLIF(r.request_json #>> '{dateRange,end}', '')::date AS last_backtest_end_date, "
                        + "NULLIF(r.request_json #>> '{dataset,version}', '') AS last_backtest_dataset_version, "
                        + "NULLIF(r.request_json ->> 'strategyVersionNo', '')::integer AS last_backtest_strategy_version_no "
                        + "FROM backtest_runs r "
                        + "JOIN strategy_versions v ON v.id = r.strategy_version_id "
                        + "JOIN backtest_results res ON res.run_id = r.run_id AND res.status = 'succeeded' "
                        + "WHERE v.strategy_id = s.id AND r.owner_id = s.owner_id AND r.status = 'succeeded' "
                        + "ORDER BY r.created_at DESC LIMIT 1"
                        + ") latest ON true "
                        + "WHERE s.owner_id = ? AND s.deleted_at IS NULL "
                        + "ORDER BY s.updated_at DESC, s.id DESC LIMIT ?",
                (rs, rowNum) -> new StrategySummary(
                        rs.getString("id"), rs.getString("name"), rs.getString("description"), rs.getString("status"),
                        rs.getString("current_version_id"), rs.getString("strategy_type"),
                        rs.getObject("updated_at", OffsetDateTime.class),
                        nullableDouble(rs, "last_total_return"),
                        nullableDouble(rs, "last_max_drawdown"),
                        nullableDouble(rs, "last_annualized_return"),
                        rs.getString("last_successful_run_id"),
                        rs.getObject("last_backtest_at", OffsetDateTime.class),
                        rs.getObject("last_backtest_start_date", java.time.LocalDate.class),
                        rs.getObject("last_backtest_end_date", java.time.LocalDate.class),
                        rs.getString("last_backtest_dataset_version"),
                        nullableInteger(rs, "last_backtest_strategy_version_no"),
                        List.of()),
                ownerId, pageSize);
        // 分类用第二条查询聚合，避免多对多 JOIN 把列表查询行数撑爆。
        Map<String, List<StrategyCategoryRef>> categories =
                categoriesFor(rows.stream().map(StrategySummary::id).toList());
        List<StrategySummary> items = rows.stream()
                .map(row -> new StrategySummary(row.id(), row.name(), row.description(), row.status(),
                        row.currentVersionId(), row.strategyType(), row.updatedAt(),
                        row.lastTotalReturn(), row.lastMaxDrawdown(), row.lastAnnualizedReturn(),
                        row.lastSuccessfulRunId(), row.lastBacktestAt(), row.lastBacktestStartDate(),
                        row.lastBacktestEndDate(), row.lastBacktestDatasetVersion(),
                        row.lastBacktestStrategyVersionNo(),
                        categories.getOrDefault(row.id(), List.of())))
                .toList();
        return new StrategyPage(items, new PageInfo(null, false, pageSize, items.size()));
    }

    /** 详情查询：只返回当前生效版本（{@code current_version_id}）的内容。 */
    @Override
    public StrategyDetail findDetailByOwner(String ownerId, String strategyId) {
        StrategyDetail detail = jdbc.queryForObject(
                "SELECT s.id, s.name, s.description, s.strategy_type, s.status, "
                        + "v.id AS version_id, v.version_no, v.code, v.parameter_schema, v.code_hash, "
                        + "v.execution_capabilities, s.updated_at "
                        + "FROM strategies s JOIN strategy_versions v ON v.id = s.current_version_id "
                        + "WHERE s.id = ? AND s.owner_id = ? AND s.deleted_at IS NULL",
                (rs, rowNum) -> new StrategyDetail(
                        rs.getString("id"), rs.getString("name"), rs.getString("description"),
                        rs.getString("strategy_type"), rs.getString("version_id"), rs.getInt("version_no"),
                        rs.getString("code"), parametersMap(rs.getString("parameter_schema")),
                        rs.getString("code_hash"), rs.getString("status"),
                        rs.getObject("updated_at", OffsetDateTime.class),
                        List.of(), parametersMap(rs.getString("execution_capabilities"))), strategyId, ownerId);
        return new StrategyDetail(detail.id(), detail.name(), detail.description(), detail.strategyType(),
                detail.currentVersionId(), detail.versionNo(), detail.code(), detail.parameters(),
                detail.codeHash(), detail.status(), detail.updatedAt(),
                categoriesFor(List.of(strategyId)).getOrDefault(strategyId, List.of()),
                detail.executionCapabilities());
    }

    /** 创建策略与 1 号版本，最后回填 {@code current_version_id}；三步在同一事务内完成。 */
    @Override
    @Transactional
    public StrategyCreated create(String ownerId, CreateStrategyRequest request, String codeHash) {
        String strategyId = Ids.generate("st_");
        String versionId = Ids.generate("sv_");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        // 不再写入 strategy_type（已废弃）；列保留以兼容旧客户端与历史回填，新建策略该列留空。
        jdbc.update("INSERT INTO strategies "
                        + "(id, owner_id, name, description, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'draft', ?, ?)",
                strategyId, ownerId, request.name(), request.description() == null ? "" : request.description(),
                now, now);
        jdbc.update("INSERT INTO strategy_versions "
                        + "(id, strategy_id, version_no, code, code_hash, status, parameter_schema, "
                        + "execution_capabilities, created_at) "
                        + "VALUES (?, ?, 1, ?, ?, 'draft', CAST(? AS jsonb), CAST(? AS jsonb), ?)",
                versionId, strategyId, request.code(), codeHash, parametersJson(request.parameters()),
                capabilitiesJson(request.parameters(), request.code()), now);
        jdbc.update("UPDATE strategies SET current_version_id = ?, updated_at = ? WHERE id = ?",
                versionId, now, strategyId);
        return new StrategyCreated(strategyId, request.name(), request.strategyType(), "draft", versionId, 1,
                codeHash, now);
    }

    /** 与 {@link #create} 相同，额外把来源模板版本写入 {@code template_version_id}。 */
    @Override
    @Transactional
    public StrategyCreated createFromTemplate(String ownerId, CreateStrategyRequest request, String templateVersionId,
                                               String codeHash) {
        String strategyId = Ids.generate("st_");
        String versionId = Ids.generate("sv_");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        // 不再写入 strategy_type（已废弃）；列保留以兼容旧客户端与历史回填，新建策略该列留空。
        jdbc.update("INSERT INTO strategies "
                        + "(id, owner_id, name, description, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'draft', ?, ?)",
                strategyId, ownerId, request.name(), request.description() == null ? "" : request.description(),
                now, now);
        jdbc.update("INSERT INTO strategy_versions "
                        + "(id, strategy_id, version_no, code, code_hash, status, parameter_schema, "
                        + "execution_capabilities, template_version_id, created_at) "
                        + "VALUES (?, ?, 1, ?, ?, 'draft', CAST(? AS jsonb), CAST(? AS jsonb), ?, ?)",
                versionId, strategyId, request.code(), codeHash, parametersJson(request.parameters()),
                capabilitiesJson(request.parameters(), request.code()), templateVersionId, now);
        jdbc.update("UPDATE strategies SET current_version_id = ?, updated_at = ? WHERE id = ?",
                versionId, now, strategyId);
        return new StrategyCreated(strategyId, request.name(), request.strategyType(), "draft", versionId, 1,
                codeHash, now);
    }

    /** 版本列表：校验策略归属后按版本号倒序返回。 */
    @Override
    public StrategyVersionPage findVersionsByOwner(String ownerId, String strategyId) {
        List<StrategyVersionSummary> rows = jdbc.query(
                "SELECT v.id, v.version_no, v.status, v.code_hash, v.template_version_id, v.created_at "
                        + "FROM strategy_versions v JOIN strategies s ON s.id = v.strategy_id "
                        + "WHERE v.strategy_id = ? AND s.owner_id = ? AND s.deleted_at IS NULL "
                        + "ORDER BY v.version_no DESC",
                (rs, rowNum) -> new StrategyVersionSummary(
                        rs.getString("id"), rs.getInt("version_no"), rs.getString("status"),
                        rs.getString("code_hash"), rs.getString("template_version_id"),
                        rs.getObject("created_at", OffsetDateTime.class)), strategyId, ownerId);
        return new StrategyVersionPage(rows);
    }

    /**
     * 更新策略：先校验归属，再用行锁串行化并发更新，计算下一版本号并插入新版本，
     * 最后切换 {@code current_version_id} 并刷新名称/描述/类型。
     */
    @Override
    @Transactional
    public StrategyUpdated update(String ownerId, String strategyId, UpdateStrategyRequest request, String codeHash) {
        String versionId = Ids.generate("sv_");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Integer owned = jdbc.queryForObject(
                "SELECT COUNT(*) FROM strategies WHERE id = ? AND owner_id = ? AND deleted_at IS NULL",
                Integer.class, strategyId, ownerId);
        if (owned == null || owned == 0) {
            throw new StrategyNotFoundException(strategyId);
        }
        // 行锁：锁定该策略行，避免并发更新拿到相同版本号。
        jdbc.queryForObject("SELECT id FROM strategies WHERE id = ? FOR UPDATE", String.class, strategyId);
        Integer nextVersion = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) + 1 FROM strategy_versions WHERE strategy_id = ?",
                Integer.class, strategyId);
        if (nextVersion == null || nextVersion < 1) {
            throw new StrategyValidationException("策略版本号计算失败");
        }
        jdbc.update("INSERT INTO strategy_versions "
                        + "(id, strategy_id, version_no, code, code_hash, status, parameter_schema, "
                        + "execution_capabilities, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'draft', CAST(? AS jsonb), CAST(? AS jsonb), ?)",
                versionId, strategyId, nextVersion, request.code(), codeHash,
                parametersJson(request.parameters()), capabilitiesJson(request.parameters(), request.code()), now);
        // 不动 strategy_type：列已废弃且冻结，避免把历史值清掉（回填要用）。
        int updated = jdbc.update("UPDATE strategies SET name = ?, description = ?, "
                        + "current_version_id = ?, updated_at = ? WHERE id = ? AND owner_id = ? AND deleted_at IS NULL",
                request.name(), request.description() == null ? "" : request.description(),
                versionId, now, strategyId, ownerId);
        if (updated == 0) {
            throw new StrategyNotFoundException(strategyId);
        }
        return new StrategyUpdated(strategyId, request.name(), request.strategyType(), "draft", versionId, nextVersion,
                codeHash, now);
    }

    /**
     * 软删除策略。首次删除成功时写审计日志；若已删除（{@code updated == 0}）则不再写审计，
     * 但需区分"已删除"（幂等成功）与"不存在/非本人"（抛 404）。
     */
    @Override
    @Transactional
    public void softDelete(String ownerId, String strategyId) {
        int updated = jdbc.update(
                "UPDATE strategies SET deleted_at = COALESCE(deleted_at, CURRENT_TIMESTAMP), "
                        + "updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND owner_id = ? AND deleted_at IS NULL",
                strategyId, ownerId);
        if (updated > 0) {
            jdbc.update("INSERT INTO audit_logs "
                            + "(id, actor_id, action, resource_type, resource_id, reason, outcome, before_json, after_json) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))",
                    Ids.generate("audit_strategy_"), ownerId,
                    "STRATEGY_DELETED", "strategy", strategyId, "用户删除策略", "SUCCESS",
                    "{\"ownerId\":\"" + ownerId + "\",\"deleted\":false}",
                    "{\"ownerId\":\"" + ownerId + "\",\"deleted\":true}");
            return;
        }

        Integer deleted = jdbc.queryForObject(
                "SELECT COUNT(*) FROM strategies WHERE id = ? AND owner_id = ? AND deleted_at IS NOT NULL",
                Integer.class, strategyId, ownerId);
        if (deleted == null || deleted == 0) {
            throw new StrategyNotFoundException(strategyId);
        }
    }

    /** 按策略 id 批量取直接归属的分类；用第二条查询聚合，避免多对多 JOIN 把主查询行数撑爆。 */
    private Map<String, List<StrategyCategoryRef>> categoriesFor(List<String> strategyIds) {
        if (strategyIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(", ", Collections.nCopies(strategyIds.size(), "?"));
        Map<String, List<StrategyCategoryRef>> result = new LinkedHashMap<>();
        // 显式转成 RowCallbackHandler：单参 lambda 在 ResultSetExtractor / RowCallbackHandler 之间有歧义。
        jdbc.query("SELECT a.strategy_id, c.id, c.name FROM strategy_category_assignments a "
                        + "JOIN strategy_categories c ON c.id = a.category_id "
                        + "WHERE a.strategy_id IN (" + placeholders + ") ORDER BY c.name",
                (RowCallbackHandler) rs -> result.computeIfAbsent(rs.getString("strategy_id"), key -> new ArrayList<>())
                        .add(new StrategyCategoryRef(rs.getString("id"), rs.getString("name"))),
                strategyIds.toArray());
        return result;
    }

    /**
     * 覆盖某策略的分类归属：先清空再按给定 ID 重建（空列表即清空）。
     *
     * <p>只写 {@code strategy_category_assignments}；调用方（{@link StrategyService}）已确认策略归属。
     * 用 {@code INSERT ... SELECT} 只关联可见（public）分类：分类不存在或不可用时插入 0 行，转成校验错误。</p>
     */
    @Override
    @Transactional
    public void replaceCategories(String strategyId, List<String> categoryIds, String actorId) {
        jdbc.update("DELETE FROM strategy_category_assignments WHERE strategy_id = ?", strategyId);
        for (String categoryId : categoryIds) {
            int inserted = jdbc.update(
                    "INSERT INTO strategy_category_assignments (strategy_id, category_id, assigned_at, assigned_by) "
                            + "SELECT ?, c.id, CURRENT_TIMESTAMP, ? FROM strategy_categories c "
                            + "WHERE c.id = ? AND c.visibility = 'public'",
                    strategyId, actorId, categoryId);
            if (inserted == 0) {
                throw new StrategyValidationException("所选分类不存在或不可用：" + categoryId);
            }
        }
    }

    /** 读取可空的 double 列：SQL NULL 映射为 {@code null} 而非 0。 */
    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    /** 读取可空的 integer 列：SQL NULL 映射为 {@code null} 而非 0。 */
    private static Integer nullableInteger(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    /** 把参数表序列化为 jsonb 文本；序列化失败视为参数不合法。 */
    private String parametersJson(java.util.Map<String, Object> parameters) {
        try {
            return objectMapper.writeValueAsString(parameters == null ? java.util.Map.of() : parameters);
        } catch (JsonProcessingException exception) {
            throw new StrategyValidationException("策略参数格式不合法");
        }
    }

    /** 按参数 schema 与入口类型派生执行能力；新版本写入时一并冻结。 */
    private String capabilitiesJson(Map<String, Object> parameters, String code) {
        Object configured = parameters == null ? null : parameters.get("strategyEntryPoint");
        String entryPoint = configured == null ? "qwesdk_callback_v1" : String.valueOf(configured);
        return parametersJson(ExecutionCapabilities.derive(parameters, code, entryPoint));
    }

    /** 把 jsonb 文本反序列化为参数表；空值返回空表，损坏则视为参数不合法。 */
    private java.util.Map<String, Object> parametersMap(String json) {
        try {
            if (json == null || json.isBlank()) return java.util.Map.of();
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {});
        } catch (JsonProcessingException exception) {
            throw new StrategyValidationException("策略参数格式不合法");
        }
    }
}
