package com.helix.quant.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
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
    /** 允许的存储模式：不可变快照、滚动视图、固定版本视图或按 cutoff 冻结的基表读取。 */
    private static final Set<String> STORAGE_MODES = Set.of(
            "immutable_table", "current_view", "versioned_view", "versioned_base",
            // 组合包：多个叶数据集版本的不可变引用集合，不含行情表
            DatasetBundleContract.BUNDLE_STORAGE_MODE);
    /** v2 允许的辅助数据组件；这些组件可登记和授权，但不能直接执行日线回测。 */
    private static final Set<String> CATALOG_COMPONENTS =
            Set.of("dimensions", "industry", "timeseries", "financial", "congestion");
    /** versioned_view/versioned_base 可登记、授权并做结构校验的辅助执行角色。 */
    private static final Set<String> AUXILIARY_EXECUTION_ROLES = Set.of(
            "industryClassification", "industryConstituents", "industryIndex",
            "marketIndexDaily", "indexConstituents",
            // 财务指标：按报告可见日 as-of 合并，不进行情面板。
            "financialMetrics",
            // 行业拥挤度只登记为展示/目录辅助数据集；因子研究与回测 Provider
            // 需先按版本化因子研究契约扩展，不能由本集合隐式授权执行。
            "industryCongestion");
    /** ClickHouse 结构目录允许的对象类型。 */
    private static final Set<String> CATALOG_OBJECT_TYPES = Set.of("table", "view", "materialized_view", "dictionary");
    /** 允许的生命周期状态筛选值。 */
    private static final Set<String> LIFECYCLE_STATUSES = Set.of("registered", "ready", "blocked", "withdrawn");
    /** 允许的质量状态筛选值。 */
    private static final Set<String> QUALITY_STATUSES = Set.of("ready", "warning", "blocked");
    /** 允许的归并方式：dataset=按数据集 id 归并。 */
    private static final Set<String> GROUP_BY_MODES = Set.of("dataset");
    /** 数据集执行能力筛选：v1 旧版可执行、v2 日线可执行、v2 仅目录。 */
    private static final Set<String> EXECUTION_CAPABILITIES = Set.of(
            "backtest_executable", "catalog_only", "legacy");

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
                enumValue(query.executionCapability(), EXECUTION_CAPABILITIES, "执行能力"),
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
        validateDatasetArtifact(request);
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
            if ("current_view".equals(storageMode) || "versioned_view".equals(storageMode)
                    || "versioned_base".equals(storageMode)) {
                require(normalized.latestCompleteTradingDate() != null, "视图数据集的最新完整交易日不能为空");
                require(normalized.commonBacktestEnd() != null, "视图数据集的公共回测结束日不能为空");
            }
        }
        // 不可变快照未显式填写时，最新完整日默认等于 coverageEnd
        if (normalized.latestCompleteTradingDate() == null && "immutable_table".equals(storageMode)) {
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
     *   <li>v1 保持日线三口径兼容；</li>
     *   <li>v2 明确区分可执行日线数据集与 catalog-only 辅助数据集；</li>
     *   <li>v2 必须携带完整 {@code structureCatalog}，逐对象和整目录摘要均须自洽；</li>
     *   <li>重算 hash 必须等于请求 {@code manifestHash}（覆盖除 manifestHash 外的全部字段）。</li>
     * </ul>
     * 任一项不满足即抛 {@link AdminDatasetValidationException}。
     */
    /**
     * 按来源类型分派产物校验。
     *
     * <p>ClickHouse Manifest 走原有的 v1/v2 校验；组合包走
     * {@link DatasetBundleContract}。两者都不可变，登记后不能原地改内容。</p>
     */
    private void validateDatasetArtifact(DatasetAdminRequest request) {
        Map<String, Object> artifact = request.manifestJson();
        require(artifact != null, "ClickHouse Manifest 或组合数据包不能为空");
        String sourceType = textValue(artifact.get("sourceType"));
        String schemaVersion = textValue(artifact.get("schemaVersion"));
        String storageMode = textValue(artifact.get("storageMode"));
        // 组合包用 sourceType + schemaVersion + storageMode 三者共同标识：
        // 只看 sourceType 的话，改坏其中一个字段会退化成 ClickHouse 校验，
        // 报出与真实原因无关的错误。
        boolean declaresBundle = DatasetBundleContract.BUNDLE_SOURCE_TYPE.equals(sourceType)
                || DatasetBundleContract.BUNDLE_SCHEMA_VERSION.equals(schemaVersion)
                || DatasetBundleContract.BUNDLE_STORAGE_MODE.equals(storageMode)
                || DatasetBundleContract.BUNDLE_STORAGE_MODE.equals(request.storageMode());
        if (declaresBundle) {
            DatasetBundleContract.validate(request, objectMapper);
            return;
        }
        require("clickhouse".equals(sourceType),
                "数据集 sourceType 必须为 clickhouse 或 dataset_bundle，实际为 " + sourceType);
        validateClickHouseManifest(request);
    }

    @SuppressWarnings("unchecked")
    private void validateClickHouseManifest(DatasetAdminRequest request) {
        // 服务端固定可访问的 ClickHouse 对象，避免浏览器提交任意数据库、表名或本地路径。
        Map<String, Object> manifest = request.manifestJson();
        require(manifest != null, "ClickHouse Manifest 不能为空");
        require("clickhouse".equals(textValue(manifest.get("sourceType"))),
                "Manifest sourceType 必须为 clickhouse");
        requireMatches(manifest, "datasetId", request.id(), "Manifest datasetId 与数据集 ID 不一致");
        requireMatches(manifest, "releaseVersion", request.version(), "Manifest releaseVersion 与数据集版本不一致");
        requireMatches(manifest, "schemaVersion", request.schemaVersion(), "Manifest schemaVersion 与登记请求不一致");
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
        String schemaVersion = textValue(manifest.get("schemaVersion"));
        if (schemaVersion.isBlank() || "v1".equals(schemaVersion)) {
            validateDailyComponent(components, "ClickHouse Manifest");
        } else if ("v2".equals(schemaVersion)) {
            requireMatches(manifest, "storageMode", normalizeStorageMode(request.storageMode()),
                    "Manifest storageMode 与登记请求不一致");
            validateV2Manifest(manifest, components, normalizeStorageMode(request.storageMode()));
        } else {
            throw new AdminDatasetValidationException("不支持的 Manifest schemaVersion: " + schemaVersion);
        }
        require(ManifestHashing.sha256(manifest, objectMapper).equals(request.manifestHash().trim()),
                "manifest hash 与 Manifest JSON 不一致");
    }

    private void validateV2Manifest(Map<String, Object> manifest, Map<String, Object> components,
                                    String storageMode) {
        Object capabilitiesValue = manifest.get("capabilities");
        require(capabilitiesValue instanceof Map<?, ?>, "v2 Manifest 缺少 capabilities");
        Map<String, Object> capabilities = castMap(capabilitiesValue, "capabilities");
        require(capabilities.get("backtestDailyExecution") instanceof Boolean,
                "v2 Manifest capabilities.backtestDailyExecution 必须为布尔值");
        require(capabilities.get("catalogOnly") instanceof Boolean,
                "v2 Manifest capabilities.catalogOnly 必须为布尔值");
        boolean execution = (Boolean) capabilities.get("backtestDailyExecution");
        boolean catalogOnly = (Boolean) capabilities.get("catalogOnly");
        require(execution != catalogOnly,
                "v2 Manifest backtestDailyExecution 与 catalogOnly 必须互为反值");

        Map<String, Map<String, Object>> catalogObjects = validateStructureCatalog(manifest);
        if ("versioned_view".equals(storageMode)) {
            validateVersionedViewMappings(manifest, execution);
        } else if ("versioned_base".equals(storageMode)) {
            validateVersionedBaseMappings(manifest, components, execution);
        }
        if (execution) {
            validateDailyComponent(components, "v2 可执行 Manifest");
            Object hash = manifest.get("componentsDdlHash");
            require(hash instanceof String && String.valueOf(hash).startsWith("sha256:"),
                    "v2 可执行 Manifest 缺少 componentsDdlHash");
            validateComponentsDdlHash(manifest, catalogObjects);
        } else {
            if (components.containsKey("daily")) {
                require(castMap(components.get("daily"), "components.daily").isEmpty(),
                        "catalogOnly Manifest 的 components.daily 只能缺省或为空对象");
            }
            boolean hasCatalogComponent = CATALOG_COMPONENTS.stream().anyMatch(components::containsKey);
            require(hasCatalogComponent, "catalogOnly Manifest 至少需要一个辅助组件");
        }

        for (String componentName : CATALOG_COMPONENTS) {
            if (!components.containsKey(componentName)) continue;
            Map<String, Object> component = castMap(components.get(componentName), "components." + componentName);
            require("default".equals(textValue(component.getOrDefault("database", "default"))),
                    "components." + componentName + ".database 必须为 default");
            Object tablesValue = component.get("tables");
            require(tablesValue instanceof List<?> && !((List<?>) tablesValue).isEmpty(),
                    "components." + componentName + ".tables 必须为非空表名列表");
            for (Object table : (List<?>) tablesValue) {
                require(table instanceof String && SAFE_CLICKHOUSE_IDENTIFIER.matcher((String) table).matches(),
                        "components." + componentName + ".tables 含非法表名");
                require(catalogObjects.containsKey(table), "结构目录缺少组件表: " + table);
            }
        }
        // structureCatalog 是登记时 default 库的完整结构快照，可以包含不属于该
        // 数据集的表。执行能力仍只由 components 与 executionMappings 决定；前面的
        // 校验已经保证每个组件表都存在于目录中。
    }

    private void validateVersionedViewMappings(Map<String, Object> manifest, boolean executableDaily) {
        Object cutoffsValue = manifest.get("sourceCutoffs");
        require(cutoffsValue instanceof Map<?, ?>, "versioned_view Manifest 缺少 sourceCutoffs");
        Map<String, Object> cutoffs = castMap(cutoffsValue, "sourceCutoffs");
        require(!cutoffs.isEmpty(), "versioned_view Manifest sourceCutoffs 不能为空");
        for (Map.Entry<String, Object> entry : cutoffs.entrySet()) {
            require(SAFE_CLICKHOUSE_IDENTIFIER.matcher(entry.getKey()).matches(),
                    "versioned_view sourceCutoffs 含非法表名");
            require(entry.getValue() instanceof String cutoff && cutoff.matches("^[0-9]+$"),
                    "versioned_view sourceCutoffs 值必须是无符号十进制字符串");
        }

        Object mappingsValue = manifest.get("executionMappings");
        require(mappingsValue instanceof Map<?, ?>, "versioned_view Manifest 缺少 executionMappings");
        Map<String, Object> mappings = castMap(mappingsValue, "executionMappings");
        require(mappings.keySet().equals(Set.of("daily", "auxiliary")),
                "versioned_view executionMappings 必须恰好包含 daily/auxiliary");

        Map<String, Object> daily = castMap(mappings.get("daily"), "executionMappings.daily");
        Set<String> expectedDaily = executableDaily ? ADJUSTMENT_MODES : Set.of();
        require(daily.keySet().equals(expectedDaily),
                executableDaily
                        ? "versioned_view executionMappings.daily 必须包含 none/qfq/hfq"
                        : "catalogOnly versioned_view executionMappings.daily 必须为空");
        validateExecutionTableMapping(daily, "executionMappings.daily");

        Map<String, Object> auxiliary = castMap(
                mappings.get("auxiliary"), "executionMappings.auxiliary");
        require(AUXILIARY_EXECUTION_ROLES.containsAll(auxiliary.keySet()),
                "versioned_view executionMappings.auxiliary 含未知角色");
        validateExecutionTableMapping(auxiliary, "executionMappings.auxiliary");
    }

    private void validateVersionedBaseMappings(Map<String, Object> manifest, Map<String, Object> components,
                                               boolean executableDaily) {
        Object cutoffsValue = manifest.get("sourceCutoffs");
        require(cutoffsValue instanceof Map<?, ?>, "versioned_base Manifest 缺少 sourceCutoffs");
        Map<String, Object> cutoffs = castMap(cutoffsValue, "sourceCutoffs");
        for (Map.Entry<String, Object> entry : cutoffs.entrySet()) {
            require(SAFE_CLICKHOUSE_IDENTIFIER.matcher(entry.getKey()).matches(),
                    "versioned_base sourceCutoffs 含非法表名");
            require(entry.getValue() instanceof String cutoff && cutoff.matches("^[0-9]+$"),
                    "versioned_base sourceCutoffs 值必须是无符号十进制字符串");
        }

        Object mappingsValue = manifest.get("executionMappings");
        require(mappingsValue instanceof Map<?, ?>, "versioned_base Manifest 缺少 executionMappings");
        Map<String, Object> mappings = castMap(mappingsValue, "executionMappings");
        require(mappings.keySet().equals(Set.of("daily", "auxiliary")),
                "versioned_base executionMappings 必须恰好包含 daily/auxiliary");

        Map<String, Object> daily = castMap(mappings.get("daily"), "executionMappings.daily");
        Set<String> expectedDaily = executableDaily ? ADJUSTMENT_MODES : Set.of();
        require(daily.keySet().equals(expectedDaily),
                executableDaily
                        ? "versioned_base executionMappings.daily 必须包含 none/qfq/hfq"
                        : "catalogOnly versioned_base executionMappings.daily 必须为空");
        validateExecutionTableMapping(daily, "executionMappings.daily");

        Map<String, Object> auxiliary = castMap(
                mappings.get("auxiliary"), "executionMappings.auxiliary");
        require(AUXILIARY_EXECUTION_ROLES.containsAll(auxiliary.keySet()),
                "versioned_base executionMappings.auxiliary 含未知角色");
        validateExecutionTableMapping(auxiliary, "executionMappings.auxiliary");
        rejectVersionedViewMappings(mappings);
        requireMappingsPresentInCutoffs(mappings, cutoffs);
        validateVersionedBaseComponentCutoffs(components, cutoffs);

        if (!executableDaily) return;
        Object adjustmentSourcesValue = manifest.get("adjustmentSources");
        require(adjustmentSourcesValue instanceof Map<?, ?>,
                "versioned_base Manifest 缺少 adjustmentSources");
        Map<String, Object> adjustmentSources = castMap(adjustmentSourcesValue, "adjustmentSources");
        require(adjustmentSources.keySet().equals(ADJUSTMENT_MODES),
                "versioned_base adjustmentSources 必须包含 none/qfq/hfq");
        for (String mode : ADJUSTMENT_MODES) {
            Map<String, Object> source = castMap(adjustmentSources.get(mode), "adjustmentSources." + mode);
            Set<String> expectedFields = "none".equals(mode) ? Set.of("price") : Set.of("price", "factor");
            require(source.keySet().equals(expectedFields),
                    "versioned_base adjustmentSources." + mode + " 字段不完整");
            for (Map.Entry<String, Object> entry : source.entrySet()) {
                require(entry.getValue() instanceof String table
                                && SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()
                                && cutoffs.containsKey(table),
                        "versioned_base adjustmentSources 表未包含在 sourceCutoffs: " + entry.getValue());
            }
            require(daily.get(mode).equals(source.get("price")),
                    "versioned_base executionMappings.daily." + mode
                            + " 必须与 adjustmentSources.price 一致");
        }
    }

    private void validateVersionedBaseComponentCutoffs(Map<String, Object> components,
                                                       Map<String, Object> topLevelCutoffs) {
        for (String componentName : CATALOG_COMPONENTS) {
            if (!components.containsKey(componentName)) continue;
            Map<String, Object> component = castMap(
                    components.get(componentName), "components." + componentName);
            boolean hasStorageMode = component.containsKey("storageMode");
            boolean hasCutoffs = component.containsKey("sourceCutoffs");
            if (!hasStorageMode && !hasCutoffs) continue;
            require(hasStorageMode && hasCutoffs
                            && "versioned_base".equals(component.get("storageMode")),
                    "components." + componentName + " 的基表投影字段不完整");
            Map<String, Object> cutoffs = castMap(
                    component.get("sourceCutoffs"), "components." + componentName + ".sourceCutoffs");
            for (Map.Entry<String, Object> entry : cutoffs.entrySet()) {
                require(SAFE_CLICKHOUSE_IDENTIFIER.matcher(entry.getKey()).matches()
                                && entry.getValue() instanceof String cutoff
                                && cutoff.matches("^[0-9]+$"),
                        "components." + componentName + ".sourceCutoffs 格式不合法");
                require(entry.getValue().equals(topLevelCutoffs.get(entry.getKey())),
                        "components." + componentName + ".sourceCutoffs 与顶层不一致: " + entry.getKey());
            }
        }
    }

    private void rejectVersionedViewMappings(Map<?, ?> mappings) {
        for (Object value : mappings.values()) {
            if (value instanceof Map<?, ?> nested) {
                rejectVersionedViewMappings(nested);
            } else if (value instanceof String table && table.startsWith("qv_")) {
                throw new AdminDatasetValidationException(
                        "versioned_base executionMappings 不得引用 qv_ 视图");
            }
        }
    }

    private void requireMappingsPresentInCutoffs(Map<?, ?> mappings, Map<String, Object> cutoffs) {
        for (Object value : mappings.values()) {
            if (value instanceof Map<?, ?> nested) {
                requireMappingsPresentInCutoffs(nested, cutoffs);
            } else if (value instanceof String table && !cutoffs.containsKey(table)) {
                throw new AdminDatasetValidationException(
                        "versioned_base executionMappings 表未包含在 sourceCutoffs: " + table);
            }
        }
    }

    private void validateExecutionTableMapping(Map<String, Object> mapping, String field) {
        for (Map.Entry<String, Object> entry : mapping.entrySet()) {
            require(SAFE_CLICKHOUSE_IDENTIFIER.matcher(entry.getKey()).matches()
                            && entry.getValue() instanceof String table
                            && SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches(),
                    field + " 含非法 ClickHouse 表映射");
        }
    }

    private void validateDailyComponent(Map<String, Object> components, String prefix) {
        Object dailyValue = components.get("daily");
        require(dailyValue instanceof Map<?, ?>, prefix + " 缺少 daily 组件");
        Map<String, Object> daily = castMap(dailyValue, "daily");
        String database = daily.get("database") == null ? "default" : textValue(daily.get("database"));
        require("default".equals(database), prefix + " daily.database 必须为 default");
        Object tablesValue = daily.get("tables");
        require(tablesValue instanceof Map<?, ?>, prefix + " 缺少 daily.tables");
        Map<String, Object> tables = castMap(tablesValue, "tables");
        for (String adjustmentMode : ADJUSTMENT_MODES) {
            Object table = tables.get(adjustmentMode);
            require(table instanceof String && SAFE_CLICKHOUSE_IDENTIFIER.matcher((String) table).matches(),
                    prefix + " 缺少合法的 " + adjustmentMode + " 表映射");
        }
    }

    private Map<String, Map<String, Object>> validateStructureCatalog(Map<String, Object> manifest) {
        Object catalogValue = manifest.get("structureCatalog");
        require(catalogValue instanceof Map<?, ?>, "v2 Manifest 缺少 structureCatalog");
        Map<String, Object> catalog = castMap(catalogValue, "structureCatalog");
        require("default".equals(textValue(catalog.get("database"))),
                "structureCatalog.database 必须为 default");
        Object objectsValue = catalog.get("objects");
        require(objectsValue instanceof List<?> && !((List<?>) objectsValue).isEmpty(),
                "structureCatalog.objects 不能为空");

        Map<String, Map<String, Object>> objectsByName = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        for (Object rawObject : (List<?>) objectsValue) {
            Map<String, Object> object = castMap(rawObject, "structureCatalog.objects");
            String name = textValue(object.get("name"));
            require(SAFE_CLICKHOUSE_IDENTIFIER.matcher(name).matches(), "structureCatalog 对象名不合法");
            require(names.add(name), "structureCatalog 对象名重复: " + name);
            require(CATALOG_OBJECT_TYPES.contains(textValue(object.get("objectType"))),
                    "structureCatalog 对象类型不合法: " + name);
            require(object.get("engine") instanceof String && !((String) object.get("engine")).isBlank(),
                    "structureCatalog 对象缺少 engine: " + name);
            validateCatalogColumns(object.get("columns"), name);
            String ddl = textValue(object.get("ddl"));
            require(!ddl.isBlank(), "structureCatalog 对象缺少 DDL: " + name);
            require(!textValue(object.get("semanticRole")).isBlank(),
                    "structureCatalog 对象缺少 semanticRole: " + name);
            require(object.get("pointInTimeSafe") instanceof Boolean,
                    "structureCatalog 对象 pointInTimeSafe 必须为布尔值: " + name);
            require(object.get("limitations") instanceof List<?>,
                    "structureCatalog 对象 limitations 必须为列表: " + name);
            String expectedDdlHash = ManifestHashing.sha256Excluding(Map.of(
                    "database", "default", "table", name, "ddl", ddl), null, objectMapper);
            require(expectedDdlHash.equals(textValue(object.get("ddlHash"))),
                    "structureCatalog 对象 ddlHash 与 DDL 不一致: " + name);
            objectsByName.put(name, object);
        }

        String expectedCatalogHash = ManifestHashing.sha256Excluding(
                catalog, "catalogHash", objectMapper);
        require(expectedCatalogHash.equals(textValue(catalog.get("catalogHash"))),
                "structureCatalog.catalogHash 与目录内容不一致");
        return objectsByName;
    }

    private void validateCatalogColumns(Object columnsValue, String objectName) {
        require(columnsValue instanceof List<?>, "structureCatalog 对象 columns 必须为列表: " + objectName);
        int expectedPosition = 1;
        for (Object rawColumn : (List<?>) columnsValue) {
            Map<String, Object> column = castMap(rawColumn, "structureCatalog.columns");
            require(column.get("position") instanceof Number number && number.intValue() == expectedPosition,
                    "structureCatalog 列 position 不连续: " + objectName);
            require(column.get("name") instanceof String name
                            && SAFE_CLICKHOUSE_IDENTIFIER.matcher(name).matches(),
                    "structureCatalog 列名不合法: " + objectName);
            require(column.get("type") instanceof String && !((String) column.get("type")).isBlank(),
                    "structureCatalog 列类型为空: " + objectName + "." + column.get("name"));
            for (String textField : List.of("defaultKind", "defaultExpression", "comment")) {
                require(column.get(textField) instanceof String,
                        "structureCatalog 列字段 " + textField + " 必须为字符串: " + objectName);
            }
            expectedPosition++;
        }
    }

    private void validateComponentsDdlHash(Map<String, Object> manifest,
                                           Map<String, Map<String, Object>> catalogObjects) {
        Map<String, Object> components = castMap(manifest.get("components"), "components");
        Map<String, Object> daily = castMap(components.get("daily"), "components.daily");
        Map<String, Object> tables = castMap(daily.get("tables"), "components.daily.tables");
        Map<String, Object> ddlByMode = new LinkedHashMap<>();
        for (String adjustmentMode : ADJUSTMENT_MODES) {
            String table = textValue(tables.get(adjustmentMode));
            Map<String, Object> object = catalogObjects.get(table);
            require(object != null, "结构目录缺少日线组件表: " + table);
            ddlByMode.put(adjustmentMode, textValue(object.get("ddl")));
        }
        String expected = ManifestHashing.sha256Excluding(Map.of(
                "database", "default", "components", ddlByMode), null, objectMapper);
        require(expected.equals(textValue(manifest.get("componentsDdlHash"))),
                "componentsDdlHash 与结构目录 DDL 不一致");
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

    /** 存储模式归一化：空值默认 immutable_table；未知模式直接拒绝。 */
    private String normalizeStorageMode(String value) {
        if (value == null || value.isBlank()) return "immutable_table";
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!STORAGE_MODES.contains(normalized)) {
            throw new AdminDatasetValidationException("不支持的数据集存储类型: " + value);
        }
        return normalized;
    }
}
