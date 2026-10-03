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

@Service
public class AdminDatasetService {
    private final AdminDatasetRepository repository;
    private final ObjectMapper objectMapper;

    private static final Pattern SAFE_COMPONENT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.-]{0,127}$");
    private static final Pattern SAFE_CLICKHOUSE_IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    private static final Set<String> ADJUSTMENT_MODES = Set.of("none", "qfq", "hfq");
    private static final Set<String> STORAGE_MODES = Set.of("immutable_table", "current_view");

    public AdminDatasetService(AdminDatasetRepository repository) {
        this(repository, new ObjectMapper());
    }

    @Autowired
    public AdminDatasetService(AdminDatasetRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public AdminDatasetPage list() {
        return repository.findAll();
    }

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
                request.latestCompleteTradingDate(), request.commonBacktestEnd(), request.pointInTime(), storageMode);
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
                    normalized.storageMode());
        }
        require(normalized.latestCompleteTradingDate() == null
                        || !normalized.latestCompleteTradingDate().isAfter(normalized.coverageEnd()),
                "最新完整交易日不能晚于覆盖结束日期");
        require(normalized.commonBacktestEnd() == null
                        || !normalized.commonBacktestEnd().isAfter(normalized.coverageEnd()),
                "公共回测结束日不能晚于覆盖结束日期");
        return repository.register(normalized, actorId);
    }

    @Transactional
    public AdminDatasetSummary publish(String datasetId, String version, String reason, String actorId) {
        return transition(datasetId, version, "ready", reason, actorId);
    }

    @Transactional
    public AdminDatasetSummary block(String datasetId, String version, String reason, String actorId) {
        return transition(datasetId, version, "blocked", reason, actorId);
    }

    @Transactional
    public AdminDatasetSummary withdraw(String datasetId, String version, String reason, String actorId) {
        return transition(datasetId, version, "withdrawn", reason, actorId);
    }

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

    private void require(boolean condition, String message) {
        if (!condition) throw new AdminDatasetValidationException(message);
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

    private String normalizeAdjustmentMode(String value) {
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "none", "不复权" -> "none";
            case "qfq", "前复权" -> "qfq";
            case "hfq", "后复权" -> "hfq";
            default -> throw new AdminDatasetValidationException("不支持的复权方式: " + value);
        };
    }

    private String normalizeStorageMode(String value) {
        if (value == null || value.isBlank()) return "immutable_table";
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!STORAGE_MODES.contains(normalized)) {
            throw new AdminDatasetValidationException("不支持的数据集存储类型: " + value);
        }
        return normalized;
    }
}
