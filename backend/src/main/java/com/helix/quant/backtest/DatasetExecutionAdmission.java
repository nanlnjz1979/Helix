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
            // 申万二级行业拥挤度：固定当前成分回溯，时点限制由结果 warning 显式声明。
            "industryCongestion", "cn-sw-congestion",
            // 财务指标：按报告可见日 as-of 合并，不进行情面板。
            "financialMetrics", "cn-stock-financials");
    private static final Set<String> ALLOWED_AUXILIARY_ROLES = Set.of(
            "industryClassification", "industryConstituents", "industryIndex",
            "marketIndexDaily", "indexConstituents", "industryCongestion",
            "financialMetrics");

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
        if (isBundle(dataset)) {
            return requireBundle(ownerId, request, strategyVersion, dataset, frozenAuxiliary);
        }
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

        Set<String> requiredRoles = requiredAuxiliaryRoles(request, strategyVersion);
        List<AuxiliaryDatasetSummary> auxiliary = frozenAuxiliary == null
                ? admitLatestAuxiliary(ownerId, request, requiredRoles)
                : admitFrozenAuxiliary(ownerId, request, requiredRoles, frozenAuxiliary);
        return new DatasetAdmissionResult(dataset, auxiliary);
    }

    /** 组合数据集没有执行能力，只通过成员引用间接生效。 */
    private boolean isBundle(DatasetVersionRecord dataset) {
        Map<String, Object> manifest = dataset.manifestJson();
        return manifest != null
                && "dataset_bundle".equals(String.valueOf(manifest.get("sourceType")));
    }

    /**
     * 展开组合数据集：挑一个主行情成员，其余成员按辅助角色使用。
     *
     * <p>组合包本身不可执行，所以主数据集由策略股票池的市场决定：A 股用
     * {@code cn-stock-daily}，ETF 用 {@code cn-etf-daily}，混合池直接拒绝。
     * 辅助角色解析到组合包冻结的成员版本，而不是目录里的最新版本——组合包的
     * 意义就是让整次回测跑在同一批数据上。</p>
     */
    private DatasetAdmissionResult requireBundle(String ownerId,
                                                 CreateBacktestRequest request,
                                                 StrategyVersionRecord strategyVersion,
                                                 DatasetVersionRecord bundle,
                                                 List<AuxiliaryDatasetSummary> frozenAuxiliary) {
        validateBundleArtifact(bundle);
        authorize(ownerId, bundle);

        Map<String, DatasetVersionRecord> members = loadBundleMembers(bundle);
        String market = inferBundleMarket(request, strategyVersion);
        String primaryId = "CN_A_ETF".equals(market) ? "cn-etf-daily" : "cn-stock-daily";
        DatasetVersionRecord primary = members.get(primaryId);
        if (primary == null) {
            throw new BacktestValidationException(
                    "BUNDLE_MEMBER_MISSING: 组合数据集缺少主行情成员 " + primaryId);
        }

        // 主数据集按既有规则完整校验：能力、生命周期、质量、覆盖、复权与映射
        validateExecutionCapability(primary);
        if (!"ready".equals(primary.lifecycleStatus())) {
            throw new BacktestValidationException("dataset 生命周期状态不允许回测");
        }
        if (!"ready".equals(primary.qualityStatus())) {
            throw new BacktestValidationException("dataset 质量状态不允许回测");
        }
        validateClickHouseManifest(primary);
        String requestedMode = normalizeAdjustmentMode(request.dataset().adjustmentMode());
        if (!supportsAdjustmentMode(primary, requestedMode)) {
            throw new BacktestValidationException("dataset adjustmentMode 不在 Manifest 支持口径中");
        }
        validateCallbackModes(request, requestedMode);
        if (request.dateRange() == null || request.dateRange().start() == null || request.dateRange().end() == null) {
            throw new BacktestValidationException("dateRange 不合法");
        }
        if (request.dateRange().start().isBefore(primary.coverageStart())
                || request.dateRange().end().isAfter(effectiveBacktestEnd(primary))) {
            throw new BacktestValidationException("dateRange 超出 dataset 覆盖范围");
        }
        validateMarketCompatibility(request, strategyVersion, primary);

        Set<String> roles = requiredAuxiliaryRoles(request, strategyVersion);
        List<AuxiliaryDatasetSummary> auxiliary = bundleAuxiliary(
                ownerId, request, roles, members, frozenAuxiliary);
        return new DatasetAdmissionResult(
                primary,
                auxiliary,
                new DatasetBundleSelection(bundle.id(), bundle.version(), bundle.manifestHash()));
    }

    private void validateBundleArtifact(DatasetVersionRecord bundle) {
        Map<String, Object> manifest = bundle.manifestJson();
        if (manifest == null
                || !"dataset_bundle".equals(String.valueOf(manifest.get("sourceType")))
                || !"dataset-bundle-v1".equals(String.valueOf(manifest.get("schemaVersion")))) {
            throw new BacktestValidationException("组合数据集必须为 dataset-bundle-v1 产物");
        }
        try {
            String expected = ManifestHashing.sha256Excluding(manifest, "bundleHash", objectMapper);
            if (!expected.equals(bundle.manifestHash())) {
                throw new BacktestValidationException("BUNDLE_INVALID: 组合数据包 hash 与目录不一致");
            }
        } catch (RuntimeException exception) {
            if (exception instanceof BacktestValidationException validationException) throw validationException;
            throw new BacktestValidationException("BUNDLE_INVALID: 组合数据包无法规范化");
        }
        if (!"ready".equals(bundle.lifecycleStatus()) || !"ready".equals(bundle.qualityStatus())) {
            throw new BacktestValidationException("组合数据集生命周期或质量状态不允许回测");
        }
    }

    /** 按组合包冻结的 id/version/hash 逐个加载成员，任一不符即拒绝。 */
    private Map<String, DatasetVersionRecord> loadBundleMembers(DatasetVersionRecord bundle) {
        Map<String, Object> manifest = bundle.manifestJson();
        Object membersValue = manifest.get("members");
        if (!(membersValue instanceof List<?> members) || members.isEmpty()) {
            throw new BacktestValidationException("BUNDLE_INVALID: 组合数据集缺少 members");
        }
        Map<String, DatasetVersionRecord> resolved = new LinkedHashMap<>();
        for (Object item : members) {
            if (!(item instanceof Map<?, ?> member)) {
                throw new BacktestValidationException("BUNDLE_INVALID: 组合数据集成员格式不合法");
            }
            String memberId = String.valueOf(member.get("datasetId"));
            String memberVersion = String.valueOf(member.get("version"));
            String memberHash = String.valueOf(member.get("manifestHash"));
            DatasetVersionRecord record = catalog.findDatasetVersion(memberId, memberVersion)
                    .orElseThrow(() -> new BacktestValidationException(
                            "BUNDLE_MEMBER_MISSING: 组合数据集成员不可用 " + memberId + "/" + memberVersion));
            if (!record.manifestHash().equals(memberHash)) {
                throw new BacktestValidationException(
                        "BUNDLE_MEMBER_HASH_MISMATCH: 组合数据集成员 hash 与目录不一致 "
                                + memberId + "/" + memberVersion);
            }
            if (!"ready".equals(record.lifecycleStatus()) || !"ready".equals(record.qualityStatus())) {
                throw new BacktestValidationException(
                        "BUNDLE_MEMBER_NOT_READY: 组合数据集成员不可用于回测 "
                                + memberId + "/" + memberVersion);
            }
            resolved.put(memberId, record);
        }
        return resolved;
    }

    /**
     * 推断组合包应展开成哪个市场的主行情。
     *
     * <p>显式 symbols 与策略源码声明的股票池都要看；两者推断出的市场必须一致。
     * 混合股票与 ETF 仍是不允许的——一次回测只能有一个行情数据集。</p>
     */
    private String inferBundleMarket(CreateBacktestRequest request,
                                     StrategyVersionRecord strategyVersion) {
        LinkedHashSet<String> inferred = new LinkedHashSet<>();
        if (request.symbols() != null) {
            for (String symbol : request.symbols()) {
                if (blank(symbol)) continue;
                String kind = inferMarket(symbol.trim());
                if (kind != null) inferred.add(kind);
            }
        }
        if (strategyVersion != null && !blank(strategyVersion.code())) {
            for (String symbol : declaredStockPool(strategyVersion.code())) {
                String kind = inferMarket(symbol.trim());
                if (kind != null) inferred.add(kind);
            }
        }
        if (inferred.size() > 1) {
            throw new BacktestValidationException(
                    "BUNDLE_MARKET_AMBIGUOUS: 策略股票池混合了 CN_A_SHARE 与 CN_A_ETF");
        }
        return inferred.isEmpty() ? "CN_A_SHARE" : inferred.iterator().next();
    }

    /** 辅助角色解析到组合包冻结的成员版本，并逐个做成员级授权。 */
    private List<AuxiliaryDatasetSummary> bundleAuxiliary(
            String ownerId,
            CreateBacktestRequest request,
            Set<String> roles,
            Map<String, DatasetVersionRecord> members,
            List<AuxiliaryDatasetSummary> frozenAuxiliary) {
        if (roles.isEmpty()) {
            if (frozenAuxiliary != null && !frozenAuxiliary.isEmpty()) {
                throw new BacktestValidationException("原回测快照包含当前请求不需要的辅助数据集");
            }
            return List.of();
        }
        Map<String, DatasetVersionRecord> byRole = new LinkedHashMap<>();
        for (String role : roles) {
            String datasetId = AUXILIARY_DATASET_BY_ROLE.get(role);
            DatasetVersionRecord record = members.get(datasetId);
            if (record == null) {
                throw new BacktestValidationException(
                        "BUNDLE_MEMBER_MISSING: 组合数据集缺少辅助数据集 " + datasetId);
            }
            byRole.put(role, record);
        }
        List<AuxiliaryDatasetSummary> result = new ArrayList<>();
        Set<String> authorized = new LinkedHashSet<>();
        for (Map.Entry<String, DatasetVersionRecord> entry : byRole.entrySet()) {
            String role = entry.getKey();
            DatasetVersionRecord record = entry.getValue();
            validateAuxiliaryDataset(role, record, request);
            authorizeOnce(ownerId, record, authorized);
            result.add(toAuxiliarySummary(role, record));
        }
        return List.copyOf(result);
    }

    private Set<String> requiredAuxiliaryRoles(CreateBacktestRequest request,
                                               StrategyVersionRecord strategyVersion) {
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
        if (strategyVersion != null && !blank(strategyVersion.code())) {
            roles.addAll(declaredAuxiliaryRoles(strategyVersion.code()));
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
                    || expected.pointInTime() != summary.pointInTime()
                    || !java.util.Objects.equals(expected.storageMode(), summary.storageMode())
                    || !java.util.Objects.equals(expected.sourceCutoffs(), summary.sourceCutoffs())) {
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
        // 财务是 as-of 数据集：最后一期报告可见后，后续交易日按最近一期前向
        // 结转，coverage.end 只是「最近可见报告日」，不是可回测的最后一天。
        // 若仍按终点校验，回测会被凭空截短一到三个月。其它辅助数据集是逐日
        // 快照，终点必须覆盖整个请求区间。
        // 这里按角色判断而不是读 pointInTime 标记：财务的 as-of 语义由
        // QWeSDK 的 load_financial_metrics 固定，历史登记版本可能仍标记为
        // false（2026-10-29 的 cn-stock-financials 就是如此）。
        boolean asOfFinancials = "financialMetrics".equals(role);
        if (request.dateRange().start().isBefore(dataset.coverageStart())
                || (!asOfFinancials && request.dateRange().end().isAfter(dataset.coverageEnd()))) {
            throw new BacktestValidationException(
                    "dateRange 超出辅助数据集 " + dataset.id() + " 覆盖范围");
        }
        String storageMode = String.valueOf(manifest.get("storageMode"));
        if ("versioned_view".equals(storageMode)) {
            validateVersionedMappings(manifest, false);
        } else if ("versioned_base".equals(storageMode)) {
            validateVersionedBaseMappings(manifest, false);
        }
        // current_view 不冻结版本：辅助数据集只记录表名、覆盖日期与 hash，
        // 不声明 sourceCutoffs。执行角色到基表的映射仍由 executionMappings 给出。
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
        // 时点安全由数据集自己声明：指数成分看 indexConstituents，财务指标看
        // financials（带 visible_date，按可见日 as-of 合并即为时点安全），
        // 行业拥挤度看 industryCongestion（当前成分固定回溯）。
        boolean pointInTime = isPointInTime(dataset, role);
        Map<String, String> coverage = Map.of(
                "start", dataset.coverageStart().toString(),
                "end", dataset.coverageEnd().toString());
        Map<String, String> executionMappings = Map.of(
                role, auxiliaryExecutionTable(dataset.manifestJson(), role));
        String storageMode = String.valueOf(dataset.manifestJson().get("storageMode"));
        Map<String, String> sourceCutoffs = "versioned_base".equals(storageMode)
                ? stringMap(dataset.manifestJson().get("sourceCutoffs"), "辅助数据集 sourceCutoffs")
                : null;
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("role", role);
        projection.put("id", dataset.id());
        projection.put("version", dataset.version());
        projection.put("manifestHash", dataset.manifestHash());
        projection.put("coverage", coverage);
        projection.put("qualityStatus", dataset.qualityStatus());
        projection.put("pointInTime", pointInTime);
        projection.put("executionMappings", executionMappings);
        if (sourceCutoffs != null) {
            projection.put("storageMode", storageMode);
            projection.put("sourceCutoffs", sourceCutoffs);
        }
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
                executionMappings,
                sourceCutoffs == null ? null : storageMode,
                sourceCutoffs);
    }

    /** 数据集对某个辅助角色是否声明了时点安全语义。 */
    private boolean isPointInTime(DatasetVersionRecord dataset, String role) {
        String pointInTimeKey = switch (role) {
            case "financialMetrics" -> "financials";
            case "industryCongestion" -> "industryCongestion";
            default -> "indexConstituents";
        };
        return dataset.pointInTime() != null
                && Boolean.TRUE.equals(dataset.pointInTime().get(pointInTimeKey));
    }

    private Map<String, String> stringMap(Object value, String field) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new BacktestValidationException(field + " 必须为对象");
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !(entry.getValue() instanceof String text)) {
                throw new BacktestValidationException(field + " 格式不合法");
            }
            result.put(key, text);
        }
        return Map.copyOf(result);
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
            } else if ("versioned_base".equals(String.valueOf(manifest.get("storageMode")))) {
                validateVersionedBaseMappings(manifest, true);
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

    private void validateVersionedBaseMappings(Map<String, Object> manifest, boolean executableDaily) {
        Object cutoffsValue = manifest.get("sourceCutoffs");
        if (!(cutoffsValue instanceof Map<?, ?> cutoffs)) {
            throw new BacktestValidationException("versioned_base 数据集 sourceCutoffs 不能为空");
        }
        for (Map.Entry<?, ?> entry : cutoffs.entrySet()) {
            if (!(entry.getKey() instanceof String table)
                    || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()
                    || !(entry.getValue() instanceof String cutoff)
                    || !cutoff.matches("^[0-9]+$")) {
                throw new BacktestValidationException(
                        "versioned_base 数据集 sourceCutoffs 格式不合法");
            }
        }

        Object mappingsValue = manifest.get("executionMappings");
        if (!(mappingsValue instanceof Map<?, ?> mappings)
                || !mappings.keySet().equals(Set.of("daily", "auxiliary"))) {
            throw new BacktestValidationException(
                    "versioned_base 数据集 executionMappings 必须恰好包含 daily/auxiliary");
        }
        Object dailyValue = mappings.get("daily");
        if (!(dailyValue instanceof Map<?, ?> daily)) {
            throw new BacktestValidationException(
                    "versioned_base 数据集 executionMappings.daily 必须为对象");
        }
        Set<String> expectedDailyModes = executableDaily
                ? REQUIRED_ADJUSTMENT_TABLES : Set.of();
        if (!daily.keySet().equals(expectedDailyModes)) {
            throw new BacktestValidationException(
                    "versioned_base 数据集 executionMappings.daily 口径不完整");
        }
        validateIdentifierMapping(daily, "executionMappings.daily");

        Object auxiliaryValue = mappings.get("auxiliary");
        if (!(auxiliaryValue instanceof Map<?, ?> auxiliary)
                || !ALLOWED_AUXILIARY_ROLES.containsAll(auxiliary.keySet())) {
            throw new BacktestValidationException(
                    "versioned_base 数据集 executionMappings.auxiliary 含未知角色");
        }
        validateIdentifierMapping(auxiliary, "executionMappings.auxiliary");
        rejectVersionedViewMappings(mappings);
        requireMappingsPresentInCutoffs(mappings, cutoffs);

        if (!executableDaily) return;
        Object adjustmentSourcesValue = manifest.get("adjustmentSources");
        if (!(adjustmentSourcesValue instanceof Map<?, ?> adjustmentSources)
                || !adjustmentSources.keySet().equals(REQUIRED_ADJUSTMENT_TABLES)) {
            throw new BacktestValidationException(
                    "versioned_base 数据集 adjustmentSources 必须包含 none/qfq/hfq");
        }
        for (String mode : REQUIRED_ADJUSTMENT_TABLES) {
            Object sourceValue = adjustmentSources.get(mode);
            if (!(sourceValue instanceof Map<?, ?> source)) {
                throw new BacktestValidationException(
                        "versioned_base 数据集 adjustmentSources." + mode + " 必须为对象");
            }
            Set<String> expectedFields = "none".equals(mode) ? Set.of("price") : Set.of("price", "factor");
            if (!source.keySet().equals(expectedFields)) {
                throw new BacktestValidationException(
                        "versioned_base 数据集 adjustmentSources." + mode + " 字段不完整");
            }
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                if (!(entry.getValue() instanceof String table)
                        || !SAFE_CLICKHOUSE_IDENTIFIER.matcher(table).matches()
                        || !cutoffs.containsKey(table)) {
                    throw new BacktestValidationException(
                            "versioned_base 数据集 adjustmentSources 表未包含在 sourceCutoffs: "
                                    + entry.getValue());
                }
            }
            if (!daily.get(mode).equals(source.get("price"))) {
                throw new BacktestValidationException(
                        "versioned_base 数据集 executionMappings.daily." + mode
                                + " 必须与 adjustmentSources.price 一致");
            }
        }
    }

    private void rejectVersionedViewMappings(Map<?, ?> mappings) {
        for (Object value : mappings.values()) {
            if (value instanceof Map<?, ?> nested) {
                rejectVersionedViewMappings(nested);
            } else if (value instanceof String table && table.startsWith("qv_")) {
                throw new BacktestValidationException(
                        "versioned_base 数据集 executionMappings 不得引用 qv_ 视图");
            }
        }
    }

    private void requireMappingsPresentInCutoffs(Map<?, ?> mappings, Map<?, ?> cutoffs) {
        for (Object value : mappings.values()) {
            if (value instanceof Map<?, ?> nested) {
                requireMappingsPresentInCutoffs(nested, cutoffs);
            } else if (value instanceof String table && !cutoffs.containsKey(table)) {
                throw new BacktestValidationException(
                        "versioned_base 数据集 executionMappings 表未包含在 sourceCutoffs: " + table);
            }
        }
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

    private List<String> declaredAuxiliaryRoles(String code) {
        List<PythonToken> tokens = tokenizePython(code);
        List<Integer> depths = new ArrayList<>(tokens.size());
        int depth = 0;
        for (PythonToken token : tokens) {
            depths.add(depth);
            if (token.type() == PythonTokenType.LBRACKET
                    || token.type() == PythonTokenType.LPAREN
                    || token.type() == PythonTokenType.LBRACE) {
                depth++;
            } else if (token.type() == PythonTokenType.RBRACKET
                    || token.type() == PythonTokenType.RPAREN
                    || token.type() == PythonTokenType.RBRACE) {
                depth = Math.max(0, depth - 1);
            }
        }

        List<List<PythonToken>> declarations = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            PythonToken token = tokens.get(i);
            if (!token.firstOnLine() || token.column() != 0 || depths.get(i) != 0
                    || token.type() != PythonTokenType.IDENT
                    || !"AUXILIARY_ROLES".equals(token.text())) {
                continue;
            }
            int equals = assignmentEquals(tokens, depths, i + 1);
            if (equals < 0) {
                throw new BacktestValidationException(
                        "AUXILIARY_ROLES 赋值语法不受支持，必须使用直接字面量声明");
            }
            int end = equals + 1;
            while (end < tokens.size()) {
                PythonToken candidate = tokens.get(end);
                if (depths.get(end) == 0
                        && (candidate.type() == PythonTokenType.NEWLINE
                        || candidate.type() == PythonTokenType.SEMICOLON)) {
                    break;
                }
                end++;
            }
            declarations.add(tokens.subList(equals + 1, end));
        }
        if (declarations.isEmpty()) return List.of();
        if (declarations.size() != 1) {
            throw new BacktestValidationException("AUXILIARY_ROLES 只能声明一次");
        }

        List<String> roles = parseAuxiliaryRolesLiteral(declarations.get(0));
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String role : roles) {
            if (role.isBlank()) {
                throw new BacktestValidationException("AUXILIARY_ROLES 的元素必须是非空字符串");
            }
            if (!unique.add(role)) {
                throw new BacktestValidationException("AUXILIARY_ROLES 包含重复角色: " + role);
            }
            if (!ALLOWED_AUXILIARY_ROLES.contains(role)) {
                throw new BacktestValidationException("AUXILIARY_ROLES 包含未知角色: " + role);
            }
        }
        return List.copyOf(unique);
    }

    private int assignmentEquals(List<PythonToken> tokens, List<Integer> depths, int start) {
        if (start >= tokens.size() || depths.get(start) != 0) return -1;
        PythonToken first = tokens.get(start);
        if (first.type() == PythonTokenType.EQUAL) return start;
        if (first.type() != PythonTokenType.COLON) return -1;
        for (int i = start + 1; i < tokens.size(); i++) {
            PythonToken token = tokens.get(i);
            if (depths.get(i) == 0 && token.type() == PythonTokenType.NEWLINE) return -1;
            if (depths.get(i) == 0 && token.type() == PythonTokenType.EQUAL) return i;
        }
        return -1;
    }

    private List<String> parseAuxiliaryRolesLiteral(List<PythonToken> tokens) {
        int start = 0;
        while (start < tokens.size() && tokens.get(start).type() == PythonTokenType.NEWLINE) start++;
        if (start >= tokens.size()) throw auxiliaryRolesLiteralError();
        PythonToken opening = tokens.get(start);
        PythonTokenType closingType;
        if (opening.type() == PythonTokenType.LBRACKET) {
            closingType = PythonTokenType.RBRACKET;
        } else if (opening.type() == PythonTokenType.LPAREN) {
            closingType = PythonTokenType.RPAREN;
        } else {
            throw auxiliaryRolesLiteralError();
        }

        List<String> roles = new ArrayList<>();
        int i = start + 1;
        boolean expectingValue = true;
        boolean lastWasComma = false;
        while (i < tokens.size()) {
            PythonToken token = tokens.get(i);
            if (token.type() == PythonTokenType.NEWLINE) {
                i++;
                continue;
            }
            if (token.type() == closingType) {
                if (opening.type() == PythonTokenType.LPAREN
                        && roles.size() == 1 && !lastWasComma) {
                    throw auxiliaryRolesLiteralError();
                }
                i++;
                while (i < tokens.size() && tokens.get(i).type() == PythonTokenType.NEWLINE) i++;
                if (i != tokens.size()) throw auxiliaryRolesLiteralError();
                return roles;
            }
            if (expectingValue) {
                if (token.type() != PythonTokenType.STRING) throw auxiliaryRolesLiteralError();
                roles.add(token.text());
                expectingValue = false;
                lastWasComma = false;
                i++;
                continue;
            }
            if (token.type() == PythonTokenType.COMMA) {
                expectingValue = true;
                lastWasComma = true;
                i++;
                continue;
            }
            throw auxiliaryRolesLiteralError();
        }
        throw auxiliaryRolesLiteralError();
    }

    private BacktestValidationException auxiliaryRolesLiteralError() {
        return new BacktestValidationException(
                "AUXILIARY_ROLES 必须是字符串列表或元组的字面量");
    }

    private List<PythonToken> tokenizePython(String source) {
        List<PythonToken> tokens = new ArrayList<>();
        int index = 0;
        int lineStart = 0;
        boolean firstOnLine = true;
        while (index < source.length()) {
            char current = source.charAt(index);
            if (current == ' ' || current == '\t' || current == '\f') {
                index++;
                continue;
            }
            if (current == '#') {
                while (index < source.length() && source.charAt(index) != '\n'
                        && source.charAt(index) != '\r') {
                    index++;
                }
                continue;
            }
            if (current == '\n' || current == '\r') {
                tokens.add(new PythonToken(PythonTokenType.NEWLINE, "\n", firstOnLine,
                        index - lineStart));
                if (current == '\r' && index + 1 < source.length() && source.charAt(index + 1) == '\n') {
                    index++;
                }
                index++;
                lineStart = index;
                firstOnLine = true;
                continue;
            }
            if (current == '\'' || current == '"') {
                int column = index - lineStart;
                int delimiterLength = index + 2 < source.length()
                        && source.charAt(index + 1) == current
                        && source.charAt(index + 2) == current ? 3 : 1;
                int contentStart = index + delimiterLength;
                int end = contentStart;
                String delimiter = String.valueOf(current).repeat(delimiterLength);
                while (end < source.length()) {
                    char candidate = source.charAt(end);
                    if (candidate == '\\') {
                        end = Math.min(source.length(), end + 2);
                        continue;
                    }
                    if (source.startsWith(delimiter, end)) {
                        break;
                    }
                    if (delimiterLength == 1 && (candidate == '\n' || candidate == '\r')) {
                        throw new BacktestValidationException(
                                "AUXILIARY_ROLES 声明无法校验：策略代码字符串未闭合");
                    }
                    if (candidate == '\n') {
                        lineStart = end + 1;
                    } else if (candidate == '\r') {
                        if (end + 1 < source.length() && source.charAt(end + 1) == '\n') {
                            end++;
                        }
                        lineStart = end + 1;
                    }
                    end++;
                }
                if (end >= source.length()) {
                    throw new BacktestValidationException(
                            "AUXILIARY_ROLES 声明无法校验：策略代码字符串未闭合");
                }
                String value = decodePythonString(source.substring(contentStart, end));
                tokens.add(new PythonToken(PythonTokenType.STRING, value, firstOnLine, column));
                firstOnLine = false;
                index = end + delimiterLength;
                continue;
            }
            if (Character.isJavaIdentifierStart(current)) {
                int end = index + 1;
                while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) end++;
                tokens.add(new PythonToken(PythonTokenType.IDENT, source.substring(index, end),
                        firstOnLine, index - lineStart));
                firstOnLine = false;
                index = end;
                continue;
            }
            int column = index - lineStart;
            PythonTokenType type;
            int length = 1;
            switch (current) {
                case '[' -> type = PythonTokenType.LBRACKET;
                case ']' -> type = PythonTokenType.RBRACKET;
                case '(' -> type = PythonTokenType.LPAREN;
                case ')' -> type = PythonTokenType.RPAREN;
                case '{' -> type = PythonTokenType.LBRACE;
                case '}' -> type = PythonTokenType.RBRACE;
                case ',' -> type = PythonTokenType.COMMA;
                case ':' -> type = PythonTokenType.COLON;
                case ';' -> type = PythonTokenType.SEMICOLON;
                case '=' -> {
                    if (index + 1 < source.length() && source.charAt(index + 1) == '=') {
                        type = PythonTokenType.EQUAL_EQUAL;
                        length = 2;
                    } else {
                        type = PythonTokenType.EQUAL;
                    }
                }
                default -> type = PythonTokenType.OTHER;
            }
            tokens.add(new PythonToken(type, source.substring(index, index + length), firstOnLine, column));
            firstOnLine = false;
            index += length;
        }
        validateBalancedBrackets(tokens);
        return tokens;
    }

    private void validateBalancedBrackets(List<PythonToken> tokens) {
        List<PythonTokenType> stack = new ArrayList<>();
        for (PythonToken token : tokens) {
            switch (token.type()) {
                case LBRACKET, LPAREN, LBRACE -> stack.add(token.type());
                case RBRACKET, RPAREN, RBRACE -> {
                    PythonTokenType expected = switch (token.type()) {
                        case RBRACKET -> PythonTokenType.LBRACKET;
                        case RPAREN -> PythonTokenType.LPAREN;
                        case RBRACE -> PythonTokenType.LBRACE;
                        default -> throw new IllegalStateException("unreachable");
                    };
                    if (stack.isEmpty() || stack.remove(stack.size() - 1) != expected) {
                        throw new BacktestValidationException(
                                "AUXILIARY_ROLES 声明无法校验：策略代码括号不匹配");
                    }
                }
                default -> {
                }
            }
        }
        if (!stack.isEmpty()) {
            throw new BacktestValidationException(
                    "AUXILIARY_ROLES 声明无法校验：策略代码括号不匹配");
        }
    }

    private String decodePythonString(String value) {
        StringBuilder decoded = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current != '\\' || i + 1 >= value.length()) {
                decoded.append(current);
                continue;
            }
            char escaped = value.charAt(++i);
            switch (escaped) {
                case 'n' -> decoded.append('\n');
                case 'r' -> decoded.append('\r');
                case 't' -> decoded.append('\t');
                case 'b' -> decoded.append('\b');
                case 'f' -> decoded.append('\f');
                case 'v' -> decoded.append('\u000B');
                case 'a' -> decoded.append('\u0007');
                case '\\', '\'', '"' -> decoded.append(escaped);
                case 'x' -> {
                    int end = Math.min(value.length(), i + 3);
                    decoded.appendCodePoint(Integer.parseInt(value.substring(i + 1, end), 16));
                    i = end - 1;
                }
                case 'u' -> {
                    int end = Math.min(value.length(), i + 5);
                    decoded.appendCodePoint(Integer.parseInt(value.substring(i + 1, end), 16));
                    i = end - 1;
                }
                case 'U' -> {
                    int end = Math.min(value.length(), i + 9);
                    decoded.appendCodePoint(Integer.parseInt(value.substring(i + 1, end), 16));
                    i = end - 1;
                }
                default -> decoded.append('\\').append(escaped);
            }
        }
        return decoded.toString();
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

    private enum PythonTokenType {
        IDENT, STRING, EQUAL, EQUAL_EQUAL, COLON, COMMA, LBRACKET, RBRACKET,
        LPAREN, RPAREN, LBRACE, RBRACE, NEWLINE, SEMICOLON, OTHER
    }

    private record PythonToken(PythonTokenType type, String text, boolean firstOnLine, int column) {
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
