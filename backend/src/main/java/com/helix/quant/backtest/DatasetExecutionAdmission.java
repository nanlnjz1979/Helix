package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.admin.ManifestHashing;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The single admission path for a dataset used by a daily backtest.
 *
 * <p>Quotes and real runs must make the same decision before charging points or
 * loading market data. This class validates catalog identity, authorization,
 * execution capability, lifecycle, quality, manifest integrity, coverage,
 * adjustment mode and market compatibility. It deliberately performs no
 * writes, so callers can use it before any irreversible business side effect.</p>
 */
final class DatasetExecutionAdmission {
    private static final Pattern SAFE_CLICKHOUSE_IDENTIFIER =
            Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,127}$");
    private static final Set<String> REQUIRED_ADJUSTMENT_TABLES = Set.of("none", "qfq", "hfq");
    private static final Pattern STOCK_POOL_ASSIGNMENT = Pattern.compile(
            "(?ms)^\\s*STOCK_POOL(?:\\s*:[^=\\n]+)?\\s*=\\s*\\[(.*?)]");
    private static final Pattern QUOTED_STRING = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"|'((?:\\\\.|[^'\\\\])*)'");
    private static final Pattern SYMBOL_DIGITS = Pattern.compile("(?<!\\d)(\\d{6})(?!\\d)");
    private static final Set<String> ETF_PREFIXES = Set.of(
            "159", "501", "510", "511", "512", "513", "515", "516", "518",
            "560", "561", "562", "563", "588");
    private static final Set<String> SHARE_PREFIXES = Set.of(
            "000", "001", "002", "003", "200", "300", "301", "430", "600", "601",
            "603", "605", "688", "689", "900", "920");
    private static final String CALLBACK_ENTRY_POINT = "qwesdk_callback_v1";
    private static final String INDUSTRY_ROTATION_ENTRY_POINT = "qwesdk_industry_rotation_v1";
    private static final Map<String, String> AUXILIARY_DATASET_BY_ROLE = Map.of(
            "industryClassification", "cn-sw-industry",
            "industryConstituents", "cn-sw-industry",
            "industryIndex", "cn-sw-industry",
            "marketIndexDaily", "cn-index-daily",
            "indexConstituents", "cn-index-daily",
            // 财务指标：按报告可见日 as-of 合并，不进行情面板。
            "financialMetrics", "cn-stock-financials");
    private static final Set<String> ALLOWED_AUXILIARY_ROLES = Set.of(
            "industryClassification", "industryConstituents", "industryIndex",
            "marketIndexDaily", "indexConstituents", "financialMetrics");

    private final BacktestCatalogRepository catalog;
    private final DatasetAuthorizationChecker authorizations;
    private final ObjectMapper objectMapper;

    DatasetExecutionAdmission(BacktestCatalogRepository catalog,
                              DatasetAuthorizationChecker authorizations,
                              ObjectMapper objectMapper) {
        this.catalog = catalog;
        this.authorizations = authorizations;
        this.objectMapper = objectMapper;
    }

    DatasetAdmissionResult requireExecutable(String ownerId, CreateBacktestRequest request,
                                              StrategyVersionRecord strategyVersion) {
        return requireExecutable(ownerId, request, strategyVersion, null);
    }

    DatasetAdmissionResult requireExecutable(String ownerId, CreateBacktestRequest request,
                                              StrategyVersionRecord strategyVersion,
                                              List<AuxiliaryDatasetSummary> frozenAuxiliary) {
        if (catalog == null) return null;
        if (request == null || request.dataset() == null) {
            throw new BacktestValidationException("dataset 不能为空");
        }
        CreateBacktestRequest.Dataset requested = request.dataset();
        if (blank(requested.id()) || blank(requested.version()) || blank(requested.manifestHash())
                || blank(requested.adjustmentMode())) {
            throw new BacktestValidationException("dataset 的 id、version、manifestHash、adjustmentMode 均不能为空");
        }

        DatasetVersionRecord dataset = catalog.findDatasetVersion(requested.id().trim(), requested.version().trim())
                .orElseThrow(() -> new BacktestValidationException("dataset 版本不存在"));
        authorize(ownerId, dataset);
        if (!dataset.manifestHash().equals(requested.manifestHash().trim())) {
            throw new BacktestValidationException("dataset manifestHash 与目录不一致");
        }
        validateExecutionCapability(dataset);
        if (!"ready".equals(dataset.lifecycleStatus())) {
            throw new BacktestValidationException("dataset 生命周期状态不允许回测");
        }
        if (!"ready".equals(dataset.qualityStatus())) {
            throw new BacktestValidationException("dataset 质量状态不允许回测");
        }
        validateClickHouseManifest(dataset);
        String requestedMode = normalizeAdjustmentMode(requested.adjustmentMode());
        if (!supportsAdjustmentMode(dataset, requestedMode)) {
            throw new BacktestValidationException("dataset adjustmentMode 不在 Manifest 支持口径中");
        }
        validateCallbackModes(request, requestedMode);
        if (request.dateRange() == null || request.dateRange().start() == null || request.dateRange().end() == null) {
            throw new BacktestValidationException("dateRange 不合法");
        }
        if (request.dateRange().start().isBefore(dataset.coverageStart())
                || request.dateRange().end().isAfter(effectiveBacktestEnd(dataset))) {
            throw new BacktestValidationException("dateRange 超出 dataset 覆盖范围");
        }
        validateMarketCompatibility(request, strategyVersion, dataset);

        Set<String> requiredRoles = requiredAuxiliaryRoles(request);
        List<AuxiliaryDatasetSummary> auxiliary = frozenAuxiliary == null
                ? admitLatestAuxiliary(ownerId, request, requiredRoles)
                : admitFrozenAuxiliary(ownerId, request, requiredRoles, frozenAuxiliary);
        return new DatasetAdmissionResult(dataset, auxiliary);
    }

    private Set<String> requiredAuxiliaryRoles(CreateBacktestRequest request) {
        LinkedHashSet<String> roles = new LinkedHashSet<>();
        if (!blank(request.benchmark())) {
            roles.add("marketIndexDaily");
        }
        if (request.stockPool() != null && request.stockPool().get("type") instanceof String type) {
            switch (type.trim().toLowerCase(Locale.ROOT)) {
                case "index" -> roles.add("indexConstituents");
                case "sw_industry" -> {
                    roles.add("industryClassification");
                    roles.add("industryConstituents");
                }
                default -> { }
            }
        }
        if (INDUSTRY_ROTATION_ENTRY_POINT.equals(blank(request.strategyEntryPoint())
                ? null : request.strategyEntryPoint().trim())) {
            roles.add("industryClassification");
            roles.add("industryConstituents");
            roles.add("industryIndex");
        }
        return roles;
    }

    private List<AuxiliaryDatasetSummary> admitLatestAuxiliary(String ownerId, CreateBacktestRequest request,
                                                                Set<String> roles) {
        if (roles.isEmpty()) return List.of();
        Map<String, DatasetVersionRecord> byDatasetId = new LinkedHashMap<>();
        List<AuxiliaryDatasetSummary> result = new ArrayList<>();
        Set<String> authorized = new LinkedHashSet<>();
        for (String role : roles) {
            String datasetId = AUXILIARY_DATASET_BY_ROLE.get(role);
            DatasetVersionRecord record = byDatasetId.computeIfAbsent(datasetId, id ->
                    catalog.findLatestReadyDataset(id)
                            .orElseThrow(() -> new BacktestValidationException(
                                    "缺少 ready 的辅助数据集: " + id + "（角色 " + role + "）")));
            validateAuxiliaryDataset(role, record, request);
            AuxiliaryDatasetSummary expected = toAuxiliarySummary(role, record);
            authorizeOnce(ownerId, record, authorized);
            result.add(expected);
        }
        return List.copyOf(result);
    }

    private List<AuxiliaryDatasetSummary> admitFrozenAuxiliary(String ownerId, CreateBacktestRequest request,
                                                                 Set<String> roles,
                                                                 List<AuxiliaryDatasetSummary> frozen) {
        if (roles.isEmpty()) {
            if (!frozen.isEmpty()) {
                throw new BacktestValidationException("原回测快照包含当前请求不需要的辅助数据集");
            }
            return List.of();
        }
        Map<String, AuxiliaryDatasetSummary> byRole = new LinkedHashMap<>();
        for (AuxiliaryDatasetSummary summary : frozen) {
            if (summary == null || blank(summary.role()) || blank(summary.id()) || blank(summary.version())
                    || blank(summary.manifestHash())) {
                throw new BacktestValidationException("原回测快照辅助数据集格式不合法");
            }
            if (byRole.putIfAbsent(summary.role(), summary) != null) {
                throw new BacktestValidationException("原回测快照辅助数据集角色重复: " + summary.role());
            }
        }
        if (!byRole.keySet().equals(roles)) {
            throw new BacktestValidationException("原回测快照缺少当前请求所需的辅助数据集角色");
        }

        List<AuxiliaryDatasetSummary> result = new ArrayList<>();
        Set<String> authorized = new LinkedHashSet<>();
        for (String role : roles) {
            AuxiliaryDatasetSummary summary = byRole.get(role);
            String expectedDatasetId = AUXILIARY_DATASET_BY_ROLE.get(role);
            if (!expectedDatasetId.equals(summary.id())) {
                throw new BacktestValidationException(
                        "辅助数据集角色 " + role + " 必须使用 " + expectedDatasetId);
            }
            DatasetVersionRecord record = catalog.findDatasetVersion(summary.id(), summary.version())
                    .orElseThrow(() -> new BacktestValidationException(
                            "冻结的辅助数据集版本不可用: " + summary.id() + "/" + summary.version()));
            if (!record.manifestHash().equals(summary.manifestHash())) {
                throw new BacktestValidationException("冻结的辅助数据集 manifestHash 与目录不一致");
            }
            validateAuxiliaryDataset(role, record, request);
            authorizeOnce(ownerId, record, authorized);
            AuxiliaryDatasetSummary expected = toAuxiliarySummary(role, record);
            if (blank(summary.projectionHash())
                    || !expected.projectionHash().equals(summary.projectionHash())
                    || !expected.executionMappings().equals(summary.executionMappings())
                    || !expected.coverage().equals(summary.coverage())
                    || !expected.qualityStatus().equals(summary.qualityStatus())
                    || expected.pointInTime() != summary.pointInTime()) {
                throw new BacktestValidationException(
                        "冻结的辅助数据集投影与目录不一致: " + summary.id() + "/" + summary.version());
            }
            // Revalidate the catalog row, but preserve the coverage and quality
            // snapshot that was frozen with the parent run.
            result.add(summary);
        }
        return List.copyOf(result);
    }

    private void validateAuxiliaryDataset(String role, DatasetVersionRecord dataset, CreateBacktestRequest request) {
        if (!"ready".equals(dataset.lifecycleStatus()) || !"ready".equals(dataset.qualityStatus())) {
            throw new BacktestValidationException(
                    "辅助数据集 " + dataset.id() + " 生命周期或质量状态不允许回测");
        }
        Map<String, Object> manifest = dataset.manifestJson();
        if (manifest == null || !"v2".equals(String.valueOf(manifest.get("schemaVersion")))
                || !"clickhouse".equals(String.valueOf(manifest.get("sourceType")))) {
            throw new BacktestValidationException(
                    "辅助数据集 " + dataset.id() + " 必须为 v2 ClickHouse Manifest");
        }
        Object capabilitiesValue = manifest.get("capabilities");
        if (!(capabilitiesValue instanceof Map<?, ?> capabilities)
                || !Boolean.FALSE.equals(capabilities.get("backtestDailyExecution"))
                || !Boolean.TRUE.equals(capabilities.get("catalogOnly"))) {
            throw new BacktestValidationException(
                    "辅助数据集 " + dataset.id() + " 必须声明 catalogOnly=true 且 backtestDailyExecution=false");
        }
        try {
            if (!ManifestHashing.sha256(manifest, objectMapper).equals(dataset.manifestHash())) {
                throw new BacktestValidationException("辅助数据集 manifestHash 与 Manifest JSON 不一致");
            }
        } catch (RuntimeException exception) {
            if (exception instanceof BacktestValidationException validationException) throw validationException;
            throw new BacktestValidationException("辅助数据集 Manifest 无法规范化");
        }
        if (!dataset.id().equals(String.valueOf(manifest.get("datasetId")))
                || !dataset.version().equals(String.valueOf(manifest.get("releaseVersion")))) {
            throw new BacktestValidationException("辅助数据集 Manifest 身份与目录不一致");
        }
        if (request.dateRange().start().isBefore(dataset.coverageStart())
                || request.dateRange().end().isAfter(dataset.coverageEnd())) {
            throw new BacktestValidationException(
                    "dateRange 超出辅助数据集 " + dataset.id() + " 覆盖范围");
        }
        if (!"versioned_view".equals(String.valueOf(manifest.get("storageMode")))) {
            throw new BacktestValidationException(
                    "辅助数据集 " + dataset.id() + " 必须使用 versioned_view 存储模式");
        }
        validateVersionedMappings(manifest, false);
        auxiliaryExecutionTable(manifest, role);
    }

    private void authorize(String ownerId, DatasetVersionRecord dataset) {
        if (authorizations != null) {
            authorizations.requireAccess(ownerId, dataset.id(), dataset.version());
        }
    }

    private void authorizeOnce(String ownerId, DatasetVersionRecord dataset, Set<String> authorized) {
        String key = dataset.id() + "\u0000" + dataset.version();
        if (authorized.add(key)) authorize(ownerId, dataset);
    }

    private AuxiliaryDatasetSummary toAuxiliarySummary(String role, DatasetVersionRecord dataset) {
        // 时点安全由数据集自己声明：指数成分看 indexConstituents，
        // 财务指标看 financials（带 visible_date，按可见日 as-of 合并即为时点安全）。
        String pointInTimeKey = "financialMetrics".equals(role) ? "financials" : "indexConstituents";
        boolean pointInTime = dataset.pointInTime() != null
                && Boolean.TRUE.equals(dataset.pointInTime().get(pointInTimeKey));
        Map<String, String> coverage = Map.of(
                "start", dataset.coverageStart().toString(),
                "end", dataset.coverageEnd().toString());
        Map<String, String> executionMappings = Map.of(
                role, auxiliaryExecutionTable(dataset.manifestJson(), role));
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", dataset.id());
        projection.put("version", dataset.version());
        projection.put("manifestHash", dataset.manifestHash());
        projection.put("coverage", coverage);
        projection.put("qualityStatus", dataset.qualityStatus());
        projection.put("pointInTime", pointInTime);
        projection.put("executionMappings", executionMappings);
        String projectionHash = ManifestHashing.sha256Excluding(
                projection, "projectionHash", objectMapper);
        return new AuxiliaryDatasetSummary(
                role,
                dataset.id(),
                dataset.version(),
                dataset.manifestHash(),
                projectionHash,
                coverage,
                dataset.qualityStatus(),
                pointInTime,
                executionMappings);
    }

    private void validateCallbackModes(CreateBacktestRequest request, String requestedSignalMode) {
        String entryPoint = blank(request.strategyEntryPoint()) ? CALLBACK_ENTRY_POINT : request.strategyEntryPoint().trim();
        if (!CALLBACK_ENTRY_POINT.equals(entryPoint)) return;
        if (!"hfq".equals(requestedSignalMode)) {
            throw new BacktestValidationException("qwesdk_callback_v1 固定使用后复权(HFQ)信号数据");
        }
        if (!blank(request.executionAdjustmentMode())
                && !"none".equals(normalizeAdjustmentMode(request.executionAdjustmentMode()))) {
            throw new BacktestValidationException(
                    "qwesdk_callback_v1 固定使用不复权(raw)成交，executionAdjustmentMode=none");
        }
    }

    @SuppressWarnings("unchecked")
    private void validateClickHouseManifest(DatasetVersionRecord dataset) {
        Map<String, Object> manifest = dataset.manifestJson();
        if (manifest == null) {
            throw new BacktestValidationException("dataset 缺少 ClickHouse Manifest");
        }
        if (!"clickhouse".equals(String.valueOf(manifest.get("sourceType")))) {
            throw new BacktestValidationException("dataset Manifest sourceType 必须为 clickhouse");
        }
        if ("v2".equals(String.valueOf(manifest.get("schemaVersion")))) {
            Object modesValue = manifest.get("adjustmentModes");
            if (!(modesValue instanceof List<?> modes) || modes.isEmpty()) {
                throw new BacktestValidationException("dataset Manifest adjustmentModes 不能为空");
            }
            for (Object mode : modes) {
                if (!(mode instanceof String text) || !REQUIRED_ADJUSTMENT_TABLES.contains(text)) {
                    throw new BacktestValidationException("dataset Manifest adjustmentModes 含非法口径");
                }
            }
            if ("versioned_view".equals(String.valueOf(manifest.get("storageMode")))) {
                validateVersionedMappings(manifest, true);
            }
        }
        try {
            if (!ManifestHashing.sha256(manifest, objectMapper).equals(dataset.manifestHash())) {
                throw new BacktestValidationException("dataset manifestHash 与 Manifest JSON 不一致");
            }
        } catch (RuntimeException exception) {
            if (exception instanceof BacktestValidationException validationException) throw validationException;
            throw new BacktestValidationException("dataset Manifest 无法规范化");
        }
        Object datasetId = manifest.get("datasetId");
        if (datasetId != null && !dataset.id().equals(String.valueOf(datasetId))) {
            throw new BacktestValidationException("dataset Manifest datasetId 与目录不一致");
        }
        Object releaseVersion = manifest.get("releaseVersion");
        if (releaseVersion != null && !dataset.version().equals(String.valueOf(releaseVersion))) {
            throw new BacktestValidationException("dataset Manifest releaseVersion 与目录不一致");
        }
        Object coverageValue = manifest.get("coverage");
        if (!(coverageValue instanceof Map<?, ?> coverage)) {
            throw new BacktestValidationException("dataset Manifest 缺少 coverage");
        }
        LocalDate manifestStart = parseManifestDate(coverage.get("start"), "coverage.start");
        LocalDate manifestEnd = parseManifestDate(coverage.get("end"), "coverage.end");
        if (manifestStart.isAfter(manifestEnd)
                || !manifestStart.equals(dataset.coverageStart())
                || !manifestEnd.equals(dataset.coverageEnd())) {
            throw new BacktestValidationException("dataset Manifest coverage 与目录不一致");
        }
        if ("versioned_view".equals(String.valueOf(manifest.get("storageMode")))) {
            return;
        }
        Object componentsValue = manifest.get("components");
        if (!(componentsValue instanceof Map<?, ?> components)) {
            throw new BacktestValidationException("dataset Manifest 缺少 components");
        }
        Object dailyValue = components.get("daily");
        if (!(dailyValue instanceof Map<?, ?> daily)) {
            throw new BacktestValidationException("dataset Manifest 缺少 daily 组件");
        }
        Object database = daily.get("database");
        if (database != null && !"default".equals(String.valueOf(database))) {
            throw new BacktestValidationException("dataset Manifest database 必须为 default");
        }
        Object tablesValue = daily.get("tables");
        if (!(tablesValue instanceof Map<?, ?> tables)) {
            throw new BacktestValidationException("dataset Manifest 缺少 daily.tables");
        }
        for (String adjustmentMode : REQUIRED_ADJUSTMENT_TABLES) {
            Object table = tables.get(adjustmentMode);
            if (!(table instanceof String tableName) || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(tableName).matches()) {
                throw new BacktestValidationException("dataset Manifest 缺少合法的 " + adjustmentMode + " 表映射");
            }
        }
    }

    private void validateVersionedMappings(Map<String, Object> manifest, boolean executableDaily) {
        Object cutoffsValue = manifest.get("sourceCutoffs");
        if (!(cutoffsValue instanceof Map<?, ?> cutoffs) || cutoffs.isEmpty()) {
            throw new BacktestValidationException("versioned_view 数据集 sourceCutoffs 不能为空");
        }
        for (Map.Entry<?, ?> entry : cutoffs.entrySet()) {
            if (!(entry.getKey() instanceof String table)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()
                    || !(entry.getValue() instanceof String cutoff)
                    || !cutoff.matches("^[0-9]+$")) {
                throw new BacktestValidationException(
                        "versioned_view 数据集 sourceCutoffs 格式不合法");
            }
        }

        Object mappingsValue = manifest.get("executionMappings");
        if (!(mappingsValue instanceof Map<?, ?> mappings)
                || !mappings.keySet().equals(Set.of("daily", "auxiliary"))) {
            throw new BacktestValidationException(
                    "versioned_view 数据集 executionMappings 必须包含 daily/auxiliary");
        }
        Object dailyValue = mappings.get("daily");
        if (!(dailyValue instanceof Map<?, ?> daily)) {
            throw new BacktestValidationException(
                    "versioned_view 数据集 executionMappings.daily 必须为对象");
        }
        Set<String> expectedDailyModes = executableDaily
                ? REQUIRED_ADJUSTMENT_TABLES : Set.of();
        if (!daily.keySet().equals(expectedDailyModes)) {
            throw new BacktestValidationException(
                    "versioned_view 数据集 executionMappings.daily 口径不完整");
        }
        validateIdentifierMapping(daily, "executionMappings.daily");

        Object auxiliaryValue = mappings.get("auxiliary");
        if (!(auxiliaryValue instanceof Map<?, ?> auxiliary)
                || !ALLOWED_AUXILIARY_ROLES.containsAll(auxiliary.keySet())) {
            throw new BacktestValidationException(
                    "versioned_view 数据集 executionMappings.auxiliary 含未知角色");
        }
        validateIdentifierMapping(auxiliary, "executionMappings.auxiliary");
    }

    private void validateIdentifierMapping(Map<?, ?> mapping, String field) {
        for (Map.Entry<?, ?> entry : mapping.entrySet()) {
            if (!(entry.getKey() instanceof String key)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(key).matches()
                    || !(entry.getValue() instanceof String table)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()) {
                throw new BacktestValidationException(field + " 含非法 ClickHouse 表映射");
            }
        }
    }

    private String auxiliaryExecutionTable(Map<String, Object> manifest, String role) {
        Object mappingsValue = manifest == null ? null : manifest.get("executionMappings");
        if (!(mappingsValue instanceof Map<?, ?> mappings)) {
            throw new BacktestValidationException("辅助数据集缺少 executionMappings");
        }
        Object auxiliaryValue = mappings.get("auxiliary");
        if (!(auxiliaryValue instanceof Map<?, ?> auxiliary)
                || !(auxiliary.get(role) instanceof String table)
                || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()) {
            throw new BacktestValidationException(
                    "辅助数据集缺少角色 " + role + " 的固定执行表映射");
        }
        return table;
    }

    private void validateExecutionCapability(DatasetVersionRecord dataset) {
        Map<String, Object> manifest = dataset.manifestJson();
        if (manifest == null || !"v2".equals(String.valueOf(manifest.get("schemaVersion")))) return;
        Object capabilitiesValue = manifest.get("capabilities");
        if (!(capabilitiesValue instanceof Map<?, ?> capabilities)
                || !Boolean.TRUE.equals(capabilities.get("backtestDailyExecution"))
                || !Boolean.FALSE.equals(capabilities.get("catalogOnly"))) {
            throw new BacktestValidationException(
                    "dataset capability 不支持普通回测：要求 backtestDailyExecution=true 且 catalogOnly=false");
        }
    }

    private boolean supportsAdjustmentMode(DatasetVersionRecord dataset, String requestedMode) {
        Map<String, Object> manifest = dataset.manifestJson();
        if (manifest != null && "v2".equals(String.valueOf(manifest.get("schemaVersion")))) {
            Object modesValue = manifest.get("adjustmentModes");
            if (!(modesValue instanceof List<?> modes)) return false;
            return modes.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(this::normalizeAdjustmentMode)
                    .anyMatch(requestedMode::equals);
        }
        return normalizeAdjustmentMode(dataset.adjustmentMode()).equals(requestedMode);
    }

    private void validateMarketCompatibility(CreateBacktestRequest request,
                                             StrategyVersionRecord strategyVersion,
                                             DatasetVersionRecord dataset) {
        Map<String, Object> manifest = dataset.manifestJson();
        Object marketValue = manifest == null ? null : manifest.get("market");
        if (!(marketValue instanceof String marketText) || marketText.isBlank()) return;
        String datasetMarket = marketText.trim().toUpperCase(Locale.ROOT);
        if (!"CN_A_SHARE".equals(datasetMarket) && !"CN_A_ETF".equals(datasetMarket)) return;

        LinkedHashSet<String> symbols = new LinkedHashSet<>();
        if (request.symbols() != null) {
            for (String symbol : request.symbols()) {
                if (!blank(symbol)) symbols.add(symbol.trim());
            }
        }
        if (strategyVersion != null && !blank(strategyVersion.code())) {
            symbols.addAll(declaredStockPool(strategyVersion.code()));
        }
        if (symbols.isEmpty()) return;

        Set<String> inferred = new LinkedHashSet<>();
        for (String symbol : symbols) {
            String kind = inferMarket(symbol);
            if (kind != null) inferred.add(kind);
        }
        if (inferred.size() > 1) {
            throw new BacktestValidationException(
                    "策略股票池混合了 CN_A_SHARE 与 CN_A_ETF，无法用单一行情数据集回测");
        }
        if (inferred.size() == 1 && !inferred.contains(datasetMarket)) {
            throw new BacktestValidationException(
                    "策略股票池推断为 " + inferred.iterator().next()
                            + "，与数据集 market=" + datasetMarket + " 不匹配");
        }
    }

    private List<String> declaredStockPool(String code) {
        Matcher assignment = STOCK_POOL_ASSIGNMENT.matcher(code);
        if (!assignment.find()) return List.of();
        Matcher value = QUOTED_STRING.matcher(assignment.group(1));
        List<String> symbols = new ArrayList<>();
        while (value.find()) {
            String symbol = value.group(1) != null ? value.group(1) : value.group(2);
            if (symbol != null && !symbol.isBlank()) symbols.add(symbol);
        }
        return symbols;
    }

    private String inferMarket(String symbol) {
        Matcher digits = SYMBOL_DIGITS.matcher(symbol);
        if (!digits.find()) return null;
        String code = digits.group(1);
        String prefix = code.substring(0, 3);
        if (ETF_PREFIXES.contains(prefix)) return "CN_A_ETF";
        if (SHARE_PREFIXES.contains(prefix)) return "CN_A_SHARE";
        return null;
    }

    private LocalDate effectiveBacktestEnd(DatasetVersionRecord dataset) {
        LocalDate end = dataset.commonBacktestEnd();
        if (end == null || end.isAfter(dataset.coverageEnd())) return dataset.coverageEnd();
        return end;
    }

    private LocalDate parseManifestDate(Object value, String field) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw new BacktestValidationException("dataset Manifest " + field + " 不能为空");
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException exception) {
            throw new BacktestValidationException("dataset Manifest " + field + " 格式不合法");
        }
    }

    private String normalizeAdjustmentMode(String value) {
        if (value == null) throw new BacktestValidationException("复权方式不能为空");
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "none", "不复权" -> "none";
            case "qfq", "前复权" -> "qfq";
            case "hfq", "后复权" -> "hfq";
            default -> throw new BacktestValidationException("复权方式不受支持");
        };
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
