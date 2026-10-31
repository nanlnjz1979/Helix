package com.helix.quant.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 数据集版本的 JDBC 持久化实现。
 *
 * <p>表：{@code dataset_versions}（版本与 Manifest 元数据）、{@code dataset_authorizations}（授权）、
 * {@code audit_logs}（审计）。JSON 列以 jsonb 存储。
 */
@Repository
public class JdbcAdminDatasetRepository implements AdminDatasetRepository {
    private final JdbcOperations jdbc;
    private final ObjectMapper objectMapper;

    /** 列表/详情统一的投影列；version_count 为该数据集 id 的版本总数（窗口计数，去重前计算）。 */
    private static final String COLUMNS =
            "dv.id, dv.version, dv.manifest_hash, dv.adjustment_mode, dv.coverage_start, "
            + "dv.coverage_end, dv.quality_status, dv.lifecycle_status, dv.source_provider, dv.license_type, "
            + "dv.market, dv.frequency, dv.time_zone, dv.service_status, dv.generated_at, dv.quality_report_ref, "
            + "dv.point_in_time_support, dv.registered_at, dv.updated_at, dv.schema_version, dv.manifest_json, "
            + "dv.component_coverage_json, dv.latest_complete_trading_date, dv.common_backtest_end, dv.point_in_time_json, "
            + "dv.display_name, dv.storage_mode, COUNT(*) OVER (PARTITION BY dv.id) AS version_count";
    /** 数据源与表名。 */
    private static final String FROM = " FROM dataset_versions dv";
    /** 复合排序模板；%1$s 为表别名（未归并为 dv，归并后为 t）。 */
    private static final String ORDER_BY_TEMPLATE =
            "CASE %1$s.lifecycle_status WHEN 'ready' THEN 0 WHEN 'registered' THEN 1 WHEN 'blocked' THEN 2 "
            + "WHEN 'withdrawn' THEN 3 ELSE 4 END, "
            + "CASE %1$s.quality_status WHEN 'ready' THEN 0 WHEN 'warning' THEN 1 WHEN 'blocked' THEN 2 ELSE 3 END, "
            + "%1$s.updated_at DESC, %1$s.id, %1$s.version";

    /** 便捷构造：使用独立 ObjectMapper，仅用于无共享 mapper 的装配/测试场景。 */
    public JdbcAdminDatasetRepository(JdbcOperations jdbc) {
        this(jdbc, new ObjectMapper());
    }

    @Autowired
    public JdbcAdminDatasetRepository(JdbcOperations jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * 分页列出数据集版本。
     *
     * <p>排序为复合优先级：生命周期（ready→registered→blocked→withdrawn）→ 质量（ready→warning→blocked）
     * → {@code updated_at} 倒序 → id → version，保证同一筛选条件下分页顺序稳定。
     * {@code groupBy=dataset} 时按数据集 id 归并，每个 id 只保留优先级最高的一行，
     * {@code total} 为数据集个数（去重后）。
     */
    @Override
    public AdminDatasetPage findPage(AdminDatasetQuery query) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> filterArgs = new ArrayList<>();
        appendFilters(where, filterArgs, query);
        boolean grouped = "dataset".equals(query.groupBy());
        String countSql = (grouped ? "SELECT COUNT(DISTINCT dv.id)" : "SELECT COUNT(*)") + FROM + where;
        Long total = jdbc.queryForObject(countSql, Long.class, filterArgs.toArray());
        String sql;
        if (grouped) {
            // DISTINCT ON (id) 按 id 归并取优先级最高的一行；窗口计数在去重前算，得到该 id 的版本总数。
            sql = "SELECT * FROM (SELECT DISTINCT ON (dv.id) " + COLUMNS + FROM + where
                    + " ORDER BY dv.id, " + String.format(ORDER_BY_TEMPLATE, "dv") + ") t ORDER BY "
                    + String.format(ORDER_BY_TEMPLATE, "t") + " LIMIT ? OFFSET ?";
        } else {
            sql = "SELECT " + COLUMNS + FROM + where + " ORDER BY "
                    + String.format(ORDER_BY_TEMPLATE, "dv") + " LIMIT ? OFFSET ?";
        }
        List<AdminDatasetSummary> items = jdbc.query(sql, (rs, row) -> map(rs), pageArgs(filterArgs, query).toArray());
        return new AdminDatasetPage(items, total == null ? 0 : total, query.page(), query.pageSize());
    }

    /** 追加筛选条件：关键词、精确 ID、生命周期、质量、存储、复权与执行能力。 */
    private void appendFilters(StringBuilder sql, List<Object> args, AdminDatasetQuery query) {
        if (query.q() != null) {
            sql.append(" AND LOWER(dv.id) LIKE ?");
            args.add("%" + query.q().toLowerCase(Locale.ROOT) + "%");
        }
        if (query.datasetId() != null) {
            // 精确匹配：聚合视图下钻某个数据集时用，不能用 contains 语义的 q。
            sql.append(" AND dv.id = ?");
            args.add(query.datasetId());
        }
        if (query.lifecycleStatus() != null) {
            sql.append(" AND dv.lifecycle_status = ?");
            args.add(query.lifecycleStatus());
        }
        if (query.qualityStatus() != null) {
            sql.append(" AND dv.quality_status = ?");
            args.add(query.qualityStatus());
        }
        if (query.storageMode() != null) {
            sql.append(" AND dv.storage_mode = ?");
            args.add(query.storageMode());
        }
        if (query.adjustmentMode() != null) {
            sql.append(" AND dv.adjustment_mode = ?");
            args.add(query.adjustmentMode());
        }
        switch (query.executionCapability() == null ? "" : query.executionCapability()) {
            case "backtest_executable" -> sql.append(" AND (dv.schema_version = 'v1' OR (dv.schema_version = 'v2'")
                    .append(" AND dv.manifest_json #>> '{capabilities,backtestDailyExecution}' = 'true'")
                    .append(" AND dv.manifest_json #>> '{capabilities,catalogOnly}' = 'false'))");
            case "catalog_only" -> sql.append(" AND dv.schema_version = 'v2'")
                    .append(" AND dv.manifest_json #>> '{capabilities,catalogOnly}' = 'true'");
            case "legacy" -> sql.append(" AND dv.schema_version = 'v1'");
            case "" -> { }
            default -> throw new IllegalArgumentException("unsupported execution capability: "
                    + query.executionCapability());
        }
    }

    /** 在筛选参数之后追加 LIMIT/OFFSET，返回完整参数列表。 */
    private List<Object> pageArgs(List<Object> filterArgs, AdminDatasetQuery query) {
        List<Object> args = new ArrayList<>(filterArgs);
        args.add(query.pageSize());
        args.add((query.page() - 1) * query.pageSize());
        return args;
    }

    /**
     * 登记数据集版本，幂等：同 id+version 已存在时——
     * hash 相同直接返回已有记录，hash 不同则抛冲突（不允许同版本改 Manifest）。
     * 生命周期初始状态固定为 {@code registered}；并发插入撞唯一键时转冲突异常。
     */
    @Override
    public AdminDatasetSummary register(DatasetAdminRequest request, String actorId) {
        List<AdminDatasetSummary> existing = jdbc.query(selectSql() + " WHERE dv.id = ? AND dv.version = ?",
                (rs, row) -> map(rs), request.id().trim(), request.version().trim());
        if (!existing.isEmpty()) {
            AdminDatasetSummary value = existing.get(0);
            if (!value.manifestHash().equals(request.manifestHash().trim())) {
                throw new AdminDatasetConflictException("同一数据集版本已经登记了不同的 manifest hash");
            }
            return value;
        }

        String qualityStatus = normalizeQualityStatus(request.qualityStatus());
        OffsetDateTime generatedAt = parseDateTime(request.generatedAt());
        try {
            jdbc.update("INSERT INTO dataset_versions (id, version, manifest_hash, adjustment_mode, coverage_start, "
                            + "coverage_end, quality_status, lifecycle_status, source_provider, license_type, market, "
                            + "frequency, time_zone, service_status, generated_at, quality_report_ref, "
                            + "point_in_time_support, registered_by, schema_version, manifest_json, component_coverage_json, "
                            + "latest_complete_trading_date, common_backtest_end, point_in_time_json, storage_mode, display_name, registered_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 'registered', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), "
                            + "CAST(? AS jsonb), ?, ?, CAST(? AS jsonb), ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                    request.id().trim(), request.version().trim(), request.manifestHash().trim(), request.adjustmentMode().trim(),
                    request.coverageStart(), request.coverageEnd(), qualityStatus,
                    textOrDefault(request.sourceProvider(), "stockdata"), request.licenseType(), request.market(),
                    request.frequency(), request.timeZone(), textOrDefault(request.serviceStatus(), "unknown"), generatedAt,
                    request.qualityReportRef(), request.pointInTimeSupport(), actorId, textOrDefault(request.schemaVersion(), "v1"),
                    json(request.manifestJson()), json(request.componentCoverage()), request.latestCompleteTradingDate(),
                    request.commonBacktestEnd(), json(request.pointInTime()), request.storageMode(), request.displayName());
        } catch (DuplicateKeyException exception) {
            throw new AdminDatasetConflictException("数据集版本已经登记，请刷新后重试");
        }
        audit(actorId, "DATASET_REGISTERED", request.id() + ":" + request.version(), "登记 stockdata manifest", "SUCCESS");
        return findOne(request.id(), request.version());
    }

    /**
     * 执行生命周期迁移。要点：
     * <ul>
     *   <li>目标状态与当前一致时直接返回（幂等）；</li>
     *   <li>发布（ready）仅允许从 registered 迁入，且质量状态为 blocked 时拒绝；</li>
     *   <li>UPDATE 带 {@code lifecycle_status = 当前值} 作为乐观条件，影响行数非 1 即说明并发变更，抛冲突；</li>
     *   <li>发布成功后追加默认公开回测授权。</li>
     * </ul>
     */
    @Override
    public AdminDatasetSummary transition(String datasetId, String version, String targetStatus,
                                          String reason, String actorId) {
        AdminDatasetSummary current = findOne(datasetId, version);
        if (current.lifecycleStatus().equals(targetStatus)) return current;
        if ("ready".equals(targetStatus)) {
            if (!"registered".equals(current.lifecycleStatus())) {
                throw new AdminDatasetConflictException("只有 registered 数据集版本可以发布");
            }
            if ("blocked".equals(current.qualityStatus())) {
                throw new AdminDatasetConflictException("质量状态为 blocked 的数据集不能发布");
            }
        }
        int updated = jdbc.update("UPDATE dataset_versions SET lifecycle_status = ?, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND version = ? AND lifecycle_status = ?",
                targetStatus, datasetId, version, current.lifecycleStatus());
        if (updated != 1) throw new AdminDatasetConflictException("数据集状态已发生变化，请刷新后重试");
        if ("ready".equals(targetStatus)) {
            grantPublicBacktestAccess(datasetId, version, actorId);
        }
        audit(actorId, "DATASET_" + targetStatus.toUpperCase(), datasetId + ":" + version, reason, "SUCCESS");
        return findOne(datasetId, version);
    }

    /**
     * 硬删除数据集版本。
     *
     * <p>先删授权行再删版本行（{@code dataset_authorizations} 有指向本表的外键）。
     * 刻意不做引用检查：{@code backtest_runs.request_json} 与
     * {@code factor_research_runs.request_snapshot} 里的数据集是 JSON 快照、没有外键，
     * 删除后历史运行仍保留自己的请求记录，只是目录里不再有对应版本。
     */
    @Override
    public void delete(String datasetId, String version, String reason, String actorId) {
        findOne(datasetId, version);
        jdbc.update("DELETE FROM dataset_authorizations WHERE dataset_id = ? AND dataset_version = ?",
                datasetId, version);
        int deleted = jdbc.update("DELETE FROM dataset_versions WHERE id = ? AND version = ?", datasetId, version);
        if (deleted != 1) throw new AdminDatasetNotFoundException(datasetId + ":" + version);
        audit(actorId, "DATASET_DELETED", datasetId + ":" + version, reason, "SUCCESS");
    }

    /** 更新显示名/市场/频率；null 保持原值、空串清空，改完刷新 {@code updated_at}。 */
    @Override
    public AdminDatasetSummary updateMetadata(String datasetId, String version,
                                              DatasetMetadataUpdateRequest request, String actorId) {
        AdminDatasetSummary current = findOne(datasetId, version);
        jdbc.update("UPDATE dataset_versions SET display_name = ?, market = ?, frequency = ?, "
                        + "updated_at = CURRENT_TIMESTAMP WHERE id = ? AND version = ?",
                merge(request.displayName(), current.displayName()),
                merge(request.market(), current.market()),
                merge(request.frequency(), current.frequency()),
                datasetId, version);
        audit(actorId, "DATASET_METADATA_UPDATED", datasetId + ":" + version, null, "SUCCESS");
        return findOne(datasetId, version);
    }

    /** 元数据合并规则：null=保持原值，空串=清空，其余 trim 后写入。 */
    private String merge(String incoming, String current) {
        if (incoming == null) return current;
        String trimmed = incoming.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 发布后追加一条 PUBLIC/BACKTEST 授权，幂等：已存在同 dataset+version+scope 的授权则不重复插入，
     * 并以 ON CONFLICT DO NOTHING 兜底并发。
     */
    private void grantPublicBacktestAccess(String datasetId, String version, String actorId) {        jdbc.update("INSERT INTO dataset_authorizations "
                        + "(id, dataset_id, dataset_version, subject_type, subject_id, scope, starts_at, reason, created_by) "
                        + "SELECT 'dsa_public_' || md5(? || ':' || ?), ?, ?, 'PUBLIC', '*', 'BACKTEST', "
                        + "CURRENT_TIMESTAMP, ?, ? WHERE NOT EXISTS (SELECT 1 FROM dataset_authorizations "
                        + "WHERE dataset_id = ? AND dataset_version = ? AND scope = 'BACKTEST') "
                        + "ON CONFLICT (id) DO NOTHING",
                datasetId, version, datasetId, version,
                "管理员发布数据集版本，默认开放回测授权", actorId, datasetId, version);
    }

    private AdminDatasetSummary findOne(String datasetId, String version) {
        List<AdminDatasetSummary> items = jdbc.query(selectSql() + " WHERE dv.id = ? AND dv.version = ?",
                (rs, row) -> map(rs), datasetId, version);
        if (items.isEmpty()) throw new AdminDatasetNotFoundException(datasetId + ":" + version);
        return items.get(0);
    }

    private String selectSql() {
        return "SELECT " + COLUMNS + FROM;
    }

    private AdminDatasetSummary map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AdminDatasetSummary(rs.getString("id"), rs.getString("version"), rs.getString("manifest_hash"),
                rs.getString("adjustment_mode"), rs.getObject("coverage_start", java.time.LocalDate.class),
                rs.getObject("coverage_end", java.time.LocalDate.class), rs.getString("quality_status"),
                rs.getString("lifecycle_status"), rs.getString("source_provider"), rs.getString("license_type"),
                rs.getString("market"), rs.getString("frequency"), rs.getString("time_zone"),
                rs.getString("service_status"), rs.getObject("generated_at", OffsetDateTime.class),
                rs.getString("quality_report_ref"), rs.getObject("point_in_time_support", Boolean.class) != null
                        && rs.getBoolean("point_in_time_support"), rs.getObject("registered_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class), rs.getString("schema_version"),
                readJson(rs.getString("manifest_json")), readJson(rs.getString("component_coverage_json")),
                rs.getObject("latest_complete_trading_date", java.time.LocalDate.class),
                rs.getObject("common_backtest_end", java.time.LocalDate.class), readJson(rs.getString("point_in_time_json")),
                rs.getString("storage_mode"), rs.getInt("version_count"), rs.getString("display_name"));
    }

    /** 质量状态归一化：passed/ready→ready，passed_with_warnings/warning→warning，blocked→blocked；其余拒绝。 */
    private String normalizeQualityStatus(String value) {
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "passed", "ready" -> "ready";
            case "passed_with_warnings", "warning" -> "warning";
            case "blocked" -> "blocked";
            default -> throw new AdminDatasetValidationException("不支持的质量状态: " + value);
        };
    }

    /** 解析 ISO-8601 时间；空值返回 null，格式非法抛校验异常。 */
    private OffsetDateTime parseDateTime(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return OffsetDateTime.parse(value.trim());
        } catch (java.time.format.DateTimeParseException exception) {
            throw new AdminDatasetValidationException("生成时间必须是 ISO-8601 时间");
        }
    }

    private String textOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String json(Map<String, Object> value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new AdminDatasetValidationException("数据集 JSON 元数据格式不合法");
        }
    }

    /** 读取 JSON 列；读取失败说明库中数据损坏，抛不可恢复状态异常（非用户输入问题）。 */
    private Map<String, Object> readJson(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("数据集 JSON 元数据损坏", exception);
        }
    }

    private void audit(String actorId, String action, String resourceId, String reason, String outcome) {
        jdbc.update("INSERT INTO audit_logs (id, actor_id, action, resource_type, resource_id, reason, outcome) "
                        + "VALUES (?, ?, ?, 'DATASET_VERSION', ?, ?, ?)",
                "audit_dataset_" + java.util.UUID.randomUUID().toString().replace("-", ""), actorId,
                action, resourceId, reason, outcome);
    }
}
