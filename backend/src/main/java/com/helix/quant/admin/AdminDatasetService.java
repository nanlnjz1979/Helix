package com.helix.quant.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 数据集（Dataset Manifest）登记与生命周期管理服务。
 *
 * <p>职责：登记 ClickHouse 数据源 Manifest、校验其契约、驱动生命周期状态迁移。
 * 生命周期状态机：{@code registered} → {@code ready}（发布）/ {@code blocked} / {@code withdrawn}，
 * 迁移合法性由 {@link AdminDatasetRepository#transition} 与库层乐观校验共同把关。
 *
 * <p>关键不变量：登记时 Manifest 正文必须与请求的口径字段一致，且 {@code manifestHash}
 * 必须等于按 {@link ManifestHashing} 规则重算的结果（防止提交后篡改 Manifest 正文）。
 */
@Service
public class AdminDatasetService {
    private final AdminDatasetRepository repository;
    private final ObjectMapper objectMapper;

    /** 数据集 ID/版本等安全组件名：首字符字母或数字，后续允许字母数字与 {@code _.-}，长度 1..128。 */
    private static final Pattern SAFE_COMPONENT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.-]{0,127}$");
    /** ClickHouse 库/表标识符：字母或下划线开头，后续字母数字下划线，长度 1..128，用于阻断 SQL 注入。 */
    private static final Pattern SAFE_CLICKHOUSE_IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    /** 允许的复权方式口径：none=不复权、qfq=前复权、hfq=后复权。 */
    private static final Set<String> ADJUSTMENT_MODES = Set.of("none", "qfq", "hfq");
    /** 允许的存储模式：immutable_table=不可变快照表；current_view=滚动当前视图。 */
    private static final Set<String> STORAGE_MODES = Set.of("immutable_table", "current_view");
    /** 允许的生命周期状态筛选值。 */
    private static final Set<String> LIFECYCLE_STATUSES = Set.of("registered", "ready", "blocked", "withdrawn");
    /** 允许的质量状态筛选值。 */
    private static final Set<String> QUALITY_STATUSES = Set.of("ready", "warning", "blocked");
    /** 允许的归并方式：dataset=按数据集 id 归并。 */
    private static final Set<String> GROUP_BY_MODES = Set.of("dataset");

    /** 便捷构造：使用独立 ObjectMapper，仅用于无共享 mapper 的装配/测试场景。 */
    public AdminDatasetService(AdminDatasetRepository repository) {
        this(repository, new ObjectMapper());
    }

    @Autowired
    public AdminDatasetService(AdminDatasetRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /**
     * 分页查询数据集版本；只读，不改变任何状态。
     *
     * <p>pageSize 缺省 50、上限 100；各筛选条件 trim 归一化（空串转 null）并校验取值合法性。
     */
    @Transactional(readOnly = true)
    public AdminDatasetPage list(AdminDatasetQuery query) {
        if (query == null) throw new AdminDatasetValidationException("数据集查询不能为空");
        int page = query.page() <= 0 ? 1 : query.page();
        int pageSize = query.pageSize() <= 0 ? 50 : query.pageSize();
        if (pageSize > 100) throw new AdminDatasetValidationException("pageSize 不能超过 100");
        return repository.findPage(new AdminDatasetQuery(
                trim(query.q()),
                trim(query.datasetId()),
                enumValue(query.lifecycleStatus(), LIFECYCLE_STATUSES, "生命周期状态"),
                enumValue(query.qualityStatus(), QUALITY_STATUSES, "质量状态"),
                enumValue(query.storageMode(), STORAGE_MODES, "存储类型"),
                enumValue(query.adjustmentMode(), ADJUSTMENT_MODES, "复权方式"),
                enumValue(query.groupBy(), GROUP_BY_MODES, "归并方式"),
                page, pageSize));
    }

    /**
     * 登记一个数据集版本。
     *
     * <p>校验顺序：必填字段 → ID/版本格式（{@link #SAFE_COMPONENT}）→ 覆盖日期区间 →
     * 复权/存储口径归一化 → {@link #validateClickHouseManifest} 校验 Manifest 契约与 hash。
     *
     * <p>副作用：写库登记（{@link AdminDatasetRepository#register}），并补全默认值——
     * 不可变快照未显式提供 {@code latestCompleteTradingDate} 时默认取 {@code coverageEnd}；
     * 存储模式缺省为 {@code immutable_table}；滚动视图则要求最新完整交易日与公共回测结束日非空。
     *
     * @param actorId 操作人用户 ID，用于审计
     * @return 落库后的数据集摘要
     * @throws AdminDatasetValidationException 任一字段非法、Manifest 契约不满足或 hash 不一致
     */
    @Transactional
    public AdminDatasetSummary register(DatasetAdminRequest request, String actorId) {
        require(request != null, "数据集登记请求不能为空");
        requireText(request.id(), "数据集 ID");
        requireText(request.version(), "数据集版本");
        require(SAFE_COMPONENT.matcher(request.id().trim()).matches(), "数据集 ID 格式不合法");
        require(SAFE_COMPONENT.matcher(request.version().trim()).matches(), "数据集版本格式不合法");
        requireText(request.manifestHash(), "manifest hash");
        require(request.coverageStart() != null && request.coverageEnd() != null,
                "数据覆盖日期不能为空");
        require(!request.coverageStart().isAfter(request.coverageEnd()), "数据覆盖开始日期不能晚于结束日期");
        requireText(request.adjustmentMode(), "复权方式");
        String adjustmentMode = normalizeAdjustmentMode(request.adjustmentMode());
        requireText(request.qualityStatus(), "质量状态");
        String storageMode = normalizeStorageMode(request.storageMode());
        validateClickHouseManifest(request);
        DatasetAdminRequest normalized = new DatasetAdminRequest(
                request.id().trim(), request.version().trim(), request.manifestHash().trim(), adjustmentMode,
                request.coverageStart(), request.coverageEnd(), request.qualityStatus(), request.sourceProvider(),
                request.licenseType(), request.market(), request.frequency(), request.timeZone(),
                request.serviceStatus(), request.generatedAt(), request.qualityReportRef(), request.pointInTimeSupport(),
                request.schemaVersion(), request.manifestJson(), request.componentCoverage(),
                request.latestCompleteTradingDate(), request.commonBacktestEnd(), request.pointInTime(), storageMode,
                trim(request.displayName()));
        if (request.storageMode() != null) {
            require(normalized.componentCoverage() != null, "数据集组件映射不能为空");
            if ("current_view".equals(storageMode)) {
                require(normalized.latestCompleteTradingDate() != null, "滚动视图的最新完整交易日不能为空");
                require(normalized.commonBacktestEnd() != null, "滚动视图的公共回测结束日不能为空");
            }
        }
        // 不可变快照未显式填写时，最新完整日默认等于 coverageEnd
        if (normalized.latestCompleteTradingDate() == null && !"current_view".equals(storageMode)) {
            normalized = new DatasetAdminRequest(
                    normalized.id(), normalized.version(), normalized.manifestHash(), normalized.adjustmentMode(),
                    normalized.coverageStart(), normalized.coverageEnd(), normalized.qualityStatus(),
                    normalized.sourceProvider(), normalized.licenseType(), normalized.market(),
                    normalized.frequency(), normalized.timeZone(), normalized.serviceStatus(),
                    normalized.generatedAt(), normalized.qualityReportRef(), normalized.pointInTimeSupport(),
                    normalized.schemaVersion(), normalized.manifestJson(), normalized.componentCoverage(),
                    normalized.coverageEnd(), normalized.commonBacktestEnd(), normalized.pointInTime(),
                    normalized.storageMode(), normalized.displayName());
        }
        require(normalized.latestCompleteTradingDate() == null
                        || !normalized.latestCompleteTradingDate().isAfter(normalized.coverageEnd()),
                "最新完整交易日不能晚于覆盖结束日期");
        require(normalized.commonBacktestEnd() == null
                        || !normalized.commonBacktestEnd().isAfter(normalized.coverageEnd()),
                "公共回测结束日不能晚于覆盖结束日期");
        return repository.register(normalized, actorId);
    }

    /** 发布：registered → ready；要求当前质量状态不为 blocked（否则拒绝发布）。 */
    @Transactional
    public AdminDatasetSummary publish(String datasetId, String version, String reason, String actorId) {
        return transition(datasetId, version, "ready", reason, actorId);
    }

    /** 阻断：任意状态 → blocked；发布前的质量校验会拦截 blocked 版本。 */
    @Transactional
    public AdminDatasetSummary block(String datasetId, String version, String reason, String actorId) {
        return transition(datasetId, version, "blocked", reason, actorId);
    }

    /** 撤回：任意状态 → withdrawn；未发布（registered）的源版本也可直接撤回。 */
    @Transactional
    public AdminDatasetSummary withdraw(String datasetId, String version, String reason, String actorId) {
        return transition(datasetId, version, "withdrawn", reason, actorId);
    }

    /**
     * 硬删除一个数据集版本（连同授权行）。
     *
     * <p>刻意不做引用检查：历史回测/因子运行的请求快照里仍保留该 id+version，只是目录里不再有对应版本。
     * 撤回（withdrawn）是终态、发布只允许从 registered 迁入，所以登记错的版本只能靠删除清理。
     */
    @Transactional
    public void delete(String datasetId, String version, String reason, String actorId) {
        requireText(datasetId, "数据集 ID");
        requireText(version, "数据集版本");
        requireText(reason, "操作原因");
        repository.delete(datasetId.trim(), version.trim(), reason.trim(), actorId);
    }

    /**
     * 更新显示名/市场/频率。
     *
     * <p>只改这三个展示/描述字段；id、版本、复权方式、Manifest 表名、覆盖区间与生命周期都不在这里改
     * ——口径或表名变了就是另一个数据集版本，应重新登记。字段长度按库列宽校验。
     */
    @Transactional
    public AdminDatasetSummary updateMetadata(String datasetId, String version,
                                              DatasetMetadataUpdateRequest request, String actorId) {
        requireText(datasetId, "数据集 ID");
        requireText(version, "数据集版本");
        if (request == null) throw new AdminDatasetValidationException("元数据更新请求不能为空");
        requireMaxLength(request.displayName(), 120, "显示名");
        requireMaxLength(request.market(), 80, "市场");
        requireMaxLength(request.frequency(), 32, "频率");
        return repository.updateMetadata(datasetId.trim(), version.trim(), request, actorId);
    }

    /** 字段长度上限校验；null（不改）与空串（清空）都放行。 */
    private void requireMaxLength(String value, int max, String field) {
        if (value != null && value.trim().length() > max) {
            throw new AdminDatasetValidationException(field + "长度不能超过 " + max + " 个字符");
        }
    }

    /**
     * 生命周期迁移的公共入口：统一做非空校验与 trim，再委托仓库执行带乐观状态校验的更新。
     *
     * @param targetStatus ready / blocked / withdrawn
     * @param reason       操作原因，写入审计日志
     */
    private AdminDatasetSummary transition(String datasetId, String version, String targetStatus,
                                           String reason, String actorId) {
        requireText(datasetId, "数据集 ID");
        requireText(version, "数据集版本");
        requireText(reason, "操作原因");
        return repository.transition(datasetId.trim(), version.trim(), targetStatus, reason.trim(), actorId);
    }

    private void requireText(String value, String field) {
        require(value != null && !value.isBlank(), field + "不能为空");
    }

    /** 去空白：null 或空白串归一化为 null。 */
    private String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 校验筛选枚举值：空值返回 null；不在白名单内抛校验异常。 */
    private String enumValue(String value, Set<String> allowed, String field) {
        String normalized = trim(value);
        if (normalized == null) return null;
        if (!allowed.contains(normalized)) throw new AdminDatasetValidationException("不支持的" + field + ": " + value);
        return normalized;
    }

    private void require(boolean condition, String message) {
        if (!condition) throw new AdminDatasetValidationException(message);
    }

    /**
     * 校验 ClickHouse Manifest 契约（登记校验范围）：
     * <ul>
     *   <li>{@code sourceType} 必须为 {@code clickhouse}；</li>
     *   <li>{@code datasetId}/{@code releaseVersion} 若存在则必须与请求一致；</li>
     *   <li>{@code coverage.start/end} 必须可解析且与请求覆盖日期完全一致；</li>
     *   <li>{@code components.daily.database} 必须为 {@code default}；</li>
     *   <li>{@code components.daily.tables} 必须给出 none/qfq/hfq 三张合法标识符表名；</li>
     *   <li>重算 hash 必须等于请求 {@code manifestHash}（覆盖除 manifestHash 外的全部字段）。</li>
     * </ul>
     * 任一项不满足即抛 {@link AdminDatasetValidationException}。
     */
    @SuppressWarnings("unchecked")
    private void validateClickHouseManifest(DatasetAdminRequest request) {
        // 服务端固定可访问的 ClickHouse 对象，避免浏览器提交任意数据库、表名或本地路径。
        Map<String, Object> manifest = request.manifestJson();
        require(manifest != null, "ClickHouse Manifest 不能为空");
        require("clickhouse".equals(textValue(manifest.get("sourceType"))),
                "Manifest sourceType 必须为 clickhouse");
        requireMatches(manifest, "datasetId", request.id(), "Manifest datasetId 与数据集 ID 不一致");
        requireMatches(manifest, "releaseVersion", request.version(), "Manifest releaseVersion 与数据集版本不一致");
        Object coverageValue = manifest.get("coverage");
        require(coverageValue instanceof Map<?, ?>, "ClickHouse Manifest 缺少 coverage");
        Map<String, Object> coverage = castMap(coverageValue, "coverage");
        LocalDate manifestStart = parseManifestDate(coverage.get("start"), "coverage.start");
        LocalDate manifestEnd = parseManifestDate(coverage.get("end"), "coverage.end");
        require(!manifestStart.isAfter(manifestEnd), "ClickHouse Manifest coverage 日期范围不合法");
        require(request.coverageStart().equals(manifestStart) && request.coverageEnd().equals(manifestEnd),
                "Manifest coverage 必须与数据集覆盖日期一致");

        Object componentsValue = manifest.get("components");
        require(componentsValue instanceof Map<?, ?>, "ClickHouse Manifest 缺少 components");
        Map<String, Object> components = castMap(componentsValue, "components");
        Object dailyValue = components.get("daily");
        require(dailyValue instanceof Map<?, ?>, "ClickHouse Manifest 缺少 daily 组件");
        Map<String, Object> daily = castMap(dailyValue, "daily");
        String database = daily.get("database") == null ? "default" : textValue(daily.get("database"));
        require("default".equals(database), "ClickHouse Manifest database 必须为 default");
        Object tablesValue = daily.get("tables");
        require(tablesValue instanceof Map<?, ?>, "ClickHouse Manifest 缺少 daily.tables");
        Map<String, Object> tables = castMap(tablesValue, "tables");
        for (String adjustmentMode : ADJUSTMENT_MODES) {
            Object table = tables.get(adjustmentMode);
            require(table instanceof String && SAFE_CLICKHOUSE_IDENTIFIER.matcher((String) table).matches(),
                    "ClickHouse Manifest 缺少合法的 " + adjustmentMode + " 表映射");
        }
        require(ManifestHashing.sha256(manifest, objectMapper).equals(request.manifestHash().trim()),
                "manifest hash 与 Manifest JSON 不一致");
    }

    private void requireMatches(Map<String, Object> manifest, String key, String expected, String message) {
        Object actual = manifest.get(key);
        require(actual == null || expected.trim().equals(textValue(actual)), message);
    }

    private String textValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private LocalDate parseManifestDate(Object value, String field) {
        require(value instanceof String && !((String) value).isBlank(),
                "ClickHouse Manifest " + field + " 不能为空");
        try {
            return LocalDate.parse(((String) value).trim());
        } catch (DateTimeParseException exception) {
            throw new AdminDatasetValidationException("ClickHouse Manifest " + field + " 格式不合法");
        }
    }

    private Map<String, Object> castMap(Object value, String field) {
        require(value instanceof Map<?, ?>, "ClickHouse Manifest " + field + " 格式不合法");
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        ((Map<?, ?>) value).forEach((key, item) -> {
            require(key instanceof String, "ClickHouse Manifest " + field + " 键名不合法");
            result.put((String) key, item);
        });
        return result;
    }

    /** 复权方式归一化：接受中英文别名，统一为 none/qfq/hfq；未知值直接拒绝。 */
    private String normalizeAdjustmentMode(String value) {
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "none", "不复权" -> "none";
            case "qfq", "前复权" -> "qfq";
            case "hfq", "后复权" -> "hfq";
            default -> throw new AdminDatasetValidationException("不支持的复权方式: " + value);
        };
    }

    /** 存储模式归一化：空值默认 immutable_table；仅允许 immutable_table/current_view，其余拒绝。 */
    private String normalizeStorageMode(String value) {
        if (value == null || value.isBlank()) return "immutable_table";
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!STORAGE_MODES.contains(normalized)) {
            throw new AdminDatasetValidationException("不支持的数据集存储类型: " + value);
        }
        return normalized;
    }
}
